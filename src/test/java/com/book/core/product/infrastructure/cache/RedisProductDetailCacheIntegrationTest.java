package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.core.product.application.result.ProductDetail;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Testcontainers
class RedisProductDetailCacheIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    private static final int WAITERS = 8;
    private static final ProductDetail DETAIL = new ProductDetail(1L, "상품", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설", null,
        BigDecimal.TEN, BigDecimal.ONE);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void 같은_상품의_동시_미스는_한_번만_로딩한다() throws Exception {
        final RedisProductDetailCache cache = new RedisProductDetailCache(redisTemplate, JsonMapper.builder().build());
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch ownerLoading = new CountDownLatch(1);
        final CountDownLatch finishLoad = new CountDownLatch(1);
        final Supplier<Optional<ProductDetail>> loader = () -> {
            loads.incrementAndGet();
            ownerLoading.countDown();
            await(finishLoad);
            return Optional.of(DETAIL);
        };

        try (final ExecutorService executor = Executors.newFixedThreadPool(WAITERS + 1)) {
            final Future<Optional<ProductDetail>> owner = executor.submit(() -> cache.getDetail(1L, loader));
            try {
                await(ownerLoading);
                final List<Future<Optional<ProductDetail>>> waiters = new ArrayList<>();
                for (int i = 0; i < WAITERS; i++) {
                    waiters.add(executor.submit(() -> cache.getDetail(1L, loader)));
                }
                assertThatThrownBy(() -> waiters.getFirst().get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                finishLoad.countDown();

                assertThat(owner.get(2, TimeUnit.SECONDS)).contains(DETAIL);
                for (final Future<Optional<ProductDetail>> waiter : waiters) {
                    assertThat(waiter.get(2, TimeUnit.SECONDS)).contains(DETAIL);
                }
                assertThat(loads).hasValue(1);
            } finally {
                finishLoad.countDown();
            }
        }
    }

    @Test
    void 없는_상품은_1분_동안_원본을_다시_조회하지_않고_없음으로_답한다() {
        final RedisProductDetailCache cache = new RedisProductDetailCache(redisTemplate, JsonMapper.builder().build());
        final AtomicInteger loads = new AtomicInteger();
        final Supplier<Optional<ProductDetail>> missing = () -> {
            loads.incrementAndGet();
            return Optional.empty();
        };

        for (int i = 0; i < 3; i++) {
            assertThat(cache.getDetail(2L, missing)).isEmpty();
        }

        assertThat(loads).hasValue(1);
        assertThat(redisTemplate.getExpire("product:{2}", TimeUnit.MILLISECONDS)).isBetween(1L, TimeUnit.MINUTES.toMillis(1));
    }

    @Test
    void 원본_조회가_실패하면_없음으로_저장하지_않고_다음_조회에서_다시_조회한다() {
        final RedisProductDetailCache cache = new RedisProductDetailCache(redisTemplate, JsonMapper.builder().build());
        final AtomicInteger loads = new AtomicInteger();
        final Supplier<Optional<ProductDetail>> failing = () -> {
            loads.incrementAndGet();
            throw new IllegalStateException("DB 오류");
        };

        assertThatThrownBy(() -> cache.getDetail(3L, failing)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cache.getDetail(3L, failing)).isInstanceOf(IllegalStateException.class);

        assertThat(loads).hasValue(2);
        assertThat(redisTemplate.hasKey("product:{3}")).isFalse();
    }

    @Test
    void 없는_상품의_동시_미스도_한_번만_조회하고_없음을_공유한다() throws Exception {
        final RedisProductDetailCache cache = new RedisProductDetailCache(redisTemplate, JsonMapper.builder().build());
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch ownerLoading = new CountDownLatch(1);
        final CountDownLatch finishLoad = new CountDownLatch(1);
        final Supplier<Optional<ProductDetail>> missing = () -> {
            loads.incrementAndGet();
            ownerLoading.countDown();
            await(finishLoad);
            return Optional.empty();
        };

        try (final ExecutorService executor = Executors.newFixedThreadPool(WAITERS + 1)) {
            final Future<Optional<ProductDetail>> owner = executor.submit(() -> cache.getDetail(4L, missing));
            try {
                await(ownerLoading);
                final List<Future<Optional<ProductDetail>>> waiters = new ArrayList<>();
                for (int i = 0; i < WAITERS; i++) {
                    waiters.add(executor.submit(() -> cache.getDetail(4L, missing)));
                }
                assertThatThrownBy(() -> waiters.getFirst().get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                finishLoad.countDown();

                assertThat(owner.get(2, TimeUnit.SECONDS)).isEmpty();
                for (final Future<Optional<ProductDetail>> waiter : waiters) {
                    assertThat(waiter.get(2, TimeUnit.SECONDS)).isEmpty();
                }
                assertThat(loads).hasValue(1);
                assertThat(redisTemplate.opsForValue().get("product:{4}")).isEqualTo("null");
                assertThat(redisTemplate.getExpire("product:{4}", TimeUnit.MILLISECONDS)).isBetween(1L, TimeUnit.MINUTES.toMillis(1));
            } finally {
                finishLoad.countDown();
            }
        }
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }
}
