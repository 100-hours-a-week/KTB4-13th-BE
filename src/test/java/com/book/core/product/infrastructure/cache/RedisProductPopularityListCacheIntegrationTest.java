package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.core.product.application.result.GetProductItemResult;
import com.book.core.product.application.result.GetProductsResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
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
import org.junit.jupiter.api.BeforeEach;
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
class RedisProductPopularityListCacheIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    private static final int WAITERS = 8;
    private static final GetProductsResult FIRST_RESULT = result(101L, "token-1");
    private static final GetProductsResult SECOND_RESULT = result(202L, "token-2");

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

    @BeforeEach
    void clearRedis() {
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushDb();
    }

    @Test
    void 첫_페이지_결과를_1시간_TTL로_캐시하고_카테고리별로_분리해_저장한다() {
        final RedisProductPopularityListCache cache = new RedisProductPopularityListCache(redisTemplate, JsonMapper.builder().build());
        final AtomicInteger allLoads = new AtomicInteger();
        final AtomicInteger categoryLoads = new AtomicInteger();

        assertThat(cache.getFirstPage(null, 20, () -> {
            allLoads.incrementAndGet();
            return FIRST_RESULT;
        })).isEqualTo(FIRST_RESULT);
        assertThat(cache.getFirstPage(null, 20, () -> {
            allLoads.incrementAndGet();
            return SECOND_RESULT;
        })).isEqualTo(FIRST_RESULT);
        assertThat(cache.getFirstPage(7L, 20, () -> {
            categoryLoads.incrementAndGet();
            return SECOND_RESULT;
        })).isEqualTo(SECOND_RESULT);

        assertThat(allLoads).hasValue(1);
        assertThat(categoryLoads).hasValue(1);
        assertThat(redisTemplate.getExpire("product-popularity-list:{product-popularity}:all:20", TimeUnit.MILLISECONDS))
            .isBetween(TimeUnit.MINUTES.toMillis(59), TimeUnit.HOURS.toMillis(1));
        assertThat(redisTemplate.getExpire("product-popularity-list:{product-popularity}:7:20", TimeUnit.MILLISECONDS))
            .isBetween(TimeUnit.MINUTES.toMillis(59), TimeUnit.HOURS.toMillis(1));
    }

    @Test
    void 세대_키를_무효화하면_모든_카테고리와_페이지_크기_캐시가_새_결과를_조회한다() {
        final RedisProductPopularityListCache cache = new RedisProductPopularityListCache(redisTemplate, JsonMapper.builder().build());
        final RedisProductCacheInvalidator invalidator = new RedisProductCacheInvalidator(redisTemplate);

        assertThat(cache.getFirstPage(null, 20, () -> FIRST_RESULT)).isEqualTo(FIRST_RESULT);
        assertThat(cache.getFirstPage(7L, 10, () -> FIRST_RESULT)).isEqualTo(FIRST_RESULT);

        invalidator.invalidatePopularityList();

        assertThat(cache.getFirstPage(null, 20, () -> SECOND_RESULT)).isEqualTo(SECOND_RESULT);
        assertThat(cache.getFirstPage(7L, 10, () -> SECOND_RESULT)).isEqualTo(SECOND_RESULT);
    }

    @Test
    void 무효화_전에_시작한_조회는_무효화_이후_오래된_결과를_캐시에_저장하지_못한다() throws Exception {
        final RedisProductPopularityListCache cache = new RedisProductPopularityListCache(redisTemplate, JsonMapper.builder().build());
        final RedisProductCacheInvalidator invalidator = new RedisProductCacheInvalidator(redisTemplate);
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        try (final ExecutorService executor = Executors.newSingleThreadExecutor()) {
            final Future<GetProductsResult> staleRead = executor.submit(() -> cache.getFirstPage(null, 20, () -> {
                loading.countDown();
                await(resume);
                return FIRST_RESULT;
            }));
            try {
                await(loading);
                invalidator.invalidate(101L);
            } finally {
                resume.countDown();
            }
            assertThat(staleRead.get(2, TimeUnit.SECONDS)).isEqualTo(FIRST_RESULT);
        }

        assertThat(cache.getFirstPage(null, 20, () -> SECOND_RESULT)).isEqualTo(SECOND_RESULT);
    }

    @Test
    void 같은_조건의_동시_미스는_한_번만_로딩한다() throws Exception {
        final RedisProductPopularityListCache cache = new RedisProductPopularityListCache(redisTemplate, JsonMapper.builder().build());
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch ownerLoading = new CountDownLatch(1);
        final CountDownLatch finishLoad = new CountDownLatch(1);
        final Supplier<GetProductsResult> loader = () -> {
            loads.incrementAndGet();
            ownerLoading.countDown();
            await(finishLoad);
            return FIRST_RESULT;
        };

        try (final ExecutorService executor = Executors.newFixedThreadPool(WAITERS + 1)) {
            final Future<GetProductsResult> owner = executor.submit(() -> cache.getFirstPage(null, 20, loader));
            try {
                await(ownerLoading);
                final List<Future<GetProductsResult>> waiters = new ArrayList<>();
                for (int i = 0; i < WAITERS; i++) {
                    waiters.add(executor.submit(() -> cache.getFirstPage(null, 20, loader)));
                }
                assertThatThrownBy(() -> waiters.getFirst().get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                finishLoad.countDown();

                assertThat(owner.get(2, TimeUnit.SECONDS)).isEqualTo(FIRST_RESULT);
                for (final Future<GetProductsResult> waiter : waiters) {
                    assertThat(waiter.get(2, TimeUnit.SECONDS)).isEqualTo(FIRST_RESULT);
                }
                assertThat(loads).hasValue(1);
            } finally {
                finishLoad.countDown();
            }
        }
    }

    private static GetProductsResult result(final long itemId, final String nextCursor) {
        return GetProductsResult.of(
            List.of(new GetProductItemResult(itemId, "상품 " + itemId, "thumb.jpg", "작가", new BigDecimal("20000"),
                new BigDecimal("18000"), 0L, 0L, BigDecimal.ZERO)),
            nextCursor);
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
