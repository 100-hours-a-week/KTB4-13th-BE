package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.result.ProductDetail;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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

    private static final ProductDetail DETAIL = new ProductDetail(1L, "상품", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설", null,
        BigDecimal.TEN, BigDecimal.ONE);
    private static final ProductDetail UPDATED_DETAIL = new ProductDetail(1L, "갱신 상품", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설",
        null, BigDecimal.TEN, BigDecimal.ONE);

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
    void 같은_상품의_동시_미스는_한_번_로딩하고_다른_상품은_독립적으로_로딩한다() throws Exception {
        final var firstInstance = cache();
        final var secondInstance = cache();
        final String key = detailKey(1L);
        firstInstance.getDetail(1L, () -> Optional.of(DETAIL));
        redisTemplate.expire(key, Duration.ofMillis(30));
        awaitExpiry(key);

        final var loads = new AtomicInteger();
        final var ownerLoading = new CountDownLatch(1);
        final var finishLoad = new CountDownLatch(1);

        try (final var executor = Executors.newFixedThreadPool(4)) {
            final var owner = executor.submit(() -> firstInstance.getDetail(1L, () -> {
                loads.incrementAndGet();
                ownerLoading.countDown();
                await(finishLoad);
                return Optional.of(DETAIL);
            }));
            try {
                await(ownerLoading);
                final var waiter = executor.submit(() -> secondInstance.getDetail(1L, () -> {
                    loads.incrementAndGet();
                    return Optional.of(DETAIL);
                }));
                assertThatThrownBy(() -> waiter.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

                final var otherKey = executor.submit(() -> secondInstance.getDetail(2L, () -> Optional.of(DETAIL)));
                assertThat(otherKey.get(2, TimeUnit.SECONDS)).contains(DETAIL);
                finishLoad.countDown();

                assertThat(List.of(owner.get(2, TimeUnit.SECONDS), waiter.get(2, TimeUnit.SECONDS))).containsOnly(Optional.of(DETAIL));
                assertThat(loads).hasValue(1);
            } finally {
                finishLoad.countDown();
            }
        } finally {
            firstInstance.stopRefreshExecutor();
            secondInstance.stopRefreshExecutor();
        }
    }

    @Test
    void 없는_상품은_1분_동안_원본을_다시_조회하지_않고_없음으로_답한다() {
        final var cache = cache();
        final var loads = new AtomicInteger();
        try {
            assertThat(cache.getDetail(901L, () -> {
                loads.incrementAndGet();
                return Optional.empty();
            })).isEmpty();
            assertThat(cache.getDetail(901L, () -> {
                loads.incrementAndGet();
                return Optional.of(DETAIL);
            })).isEmpty();

            assertThat(loads).hasValue(1);
            assertThat(redisTemplate.opsForHash().get(detailKey(901L), "value")).isEqualTo("null");
            assertThat(redisTemplate.getExpire(detailKey(901L), TimeUnit.MILLISECONDS)).isBetween(1L, TimeUnit.MINUTES.toMillis(1));
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    void 없는_상품의_동시_미스도_한_번만_조회하고_없음을_공유한다() throws Exception {
        final var first = cache();
        final var second = cache();
        final var loads = new AtomicInteger();
        final var ownerLoading = new CountDownLatch(1);
        final var finishLoad = new CountDownLatch(1);

        try (final var executor = Executors.newFixedThreadPool(4)) {
            final var owner = executor.submit(() -> first.getDetail(902L, () -> {
                loads.incrementAndGet();
                ownerLoading.countDown();
                await(finishLoad);
                return Optional.empty();
            }));
            try {
                await(ownerLoading);
                final var waiter = executor.submit(() -> second.getDetail(902L, () -> {
                    loads.incrementAndGet();
                    return Optional.empty();
                }));
                assertThatThrownBy(() -> waiter.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                finishLoad.countDown();

                assertThat(owner.get(2, TimeUnit.SECONDS)).isEmpty();
                assertThat(waiter.get(2, TimeUnit.SECONDS)).isEmpty();
                assertThat(loads).hasValue(1);
            } finally {
                finishLoad.countDown();
            }
        } finally {
            first.stopRefreshExecutor();
            second.stopRefreshExecutor();
        }
    }

    @Test
    void Hash는_fresh_구간에는_로딩하지_않고_stale_동시_요청에는_한_번만_갱신한다() throws Exception {
        final var first = cache();
        final var second = cache();
        final String key = detailKey(100L);
        final var loading = new CountDownLatch(1);
        final var finish = new CountDownLatch(1);
        final var loads = new AtomicInteger();
        final Supplier<Optional<ProductDetail>> loader = () -> {
            loads.incrementAndGet();
            loading.countDown();
            await(finish);
            return Optional.of(UPDATED_DETAIL);
        };

        try (final var callers = Executors.newFixedThreadPool(4)) {
            final String json = JsonMapper.builder().build().writeValueAsString(DETAIL);
            assertThat(first.getDetail(100L, () -> Optional.of(DETAIL))).contains(DETAIL);
            assertThat(redisTemplate.opsForHash().get(key, "value")).isEqualTo(json);
            assertThat(Long.parseLong((String) redisTemplate.opsForHash().get(key, "fetchedAtMs"))).isPositive();
            assertThat(redisTemplate.getExpire(key, TimeUnit.MILLISECONDS)).isBetween(1L, 10_000L);
            assertThat(first.getDetail(100L, loader)).contains(DETAIL);
            assertThat(loads).hasValue(0);

            markStale(key);

            assertThat(first.getDetail(100L, loader)).contains(DETAIL);
            await(loading);
            final var requests = callers.<Optional<ProductDetail>>invokeAll(Collections.nCopies(8, () -> second.getDetail(100L, loader)));
            for (final var request : requests) {
                assertThat(request.get()).contains(DETAIL);
            }
            assertThat(loads).hasValue(1);

            finish.countDown();
            awaitUnlock(100L);
            assertThat(first.getDetail(100L, loader)).contains(UPDATED_DETAIL);
            assertThat(redisTemplate.opsForHash().get(key, "value"))
                .isEqualTo(JsonMapper.builder().build().writeValueAsString(UPDATED_DETAIL));
            assertThat(redisTemplate.opsForHash().get(key, "fetchedAtMs")).isNotEqualTo("0");
        } finally {
            finish.countDown();
            first.stopRefreshExecutor();
            second.stopRefreshExecutor();
        }
    }

    @Test
    void 로더_예외를_그대로_전파하고_락을_해제해_다음_요청이_다시_로딩할_수_있다() {
        final var cache = cache();
        final var failure = new CoreException(ErrorCode.PRODUCT_NOT_FOUND);
        try {
            assertThatThrownBy(() -> cache.getDetail(3L, () -> {
                throw failure;
            })).isSameAs(failure);
            assertThat(redisTemplate.hasKey(detailKey(3L))).isFalse();
            assertThat(redisTemplate.hasKey(lockKey(3L))).isFalse();
            assertThat(cache.getDetail(3L, () -> Optional.of(DETAIL))).contains(DETAIL);
            assertThat(redisTemplate.getExpire(detailKey(3L), TimeUnit.MILLISECONDS)).isBetween(1L, 10_000L);
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    void 만료된_소유자도_상세를_저장하지만_새_소유자의_락은_지우지_못한다() {
        final var cache = cache();
        final String key = detailKey(4L);
        final String lock = lockKey(4L);
        try {
            assertThat(cache.getDetail(4L, () -> {
                assertThat(redisTemplate.getExpire(lock, TimeUnit.MILLISECONDS)).isBetween(1L, 3_000L);
                assertThat(redisTemplate.expire(lock, Duration.ZERO)).isTrue();
                assertThat(redisTemplate.opsForValue().setIfAbsent(lock, "next-owner", Duration.ofSeconds(3))).isTrue();
                return Optional.of(DETAIL);
            })).contains(DETAIL);
            assertThat(redisTemplate.opsForHash().get(key, "value")).isEqualTo(JsonMapper.builder().build().writeValueAsString(DETAIL));
            assertThat(redisTemplate.opsForValue().get(lock)).isEqualTo("next-owner");
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    @Timeout(4)
    void 대기_한도를_넘으면_DB를_읽거나_락을_해제하지_않고_예외를_던진다() {
        final var cache = cache();
        final String lock = lockKey(5L);
        redisTemplate.opsForValue().set(lock, "owner", Duration.ofSeconds(10));
        try {
            assertThatThrownBy(() -> cache.getDetail(5L, () -> {
                throw new AssertionError("대기 한도를 넘은 요청은 DB를 읽지 않아야 합니다.");
            })).isInstanceOf(IllegalStateException.class).hasMessageContaining("timeout");
            assertThat(redisTemplate.opsForValue().get(lock)).isEqualTo("owner");
            assertThat(redisTemplate.hasKey(detailKey(5L))).isFalse();
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    void 기존_문자열_캐시는_삭제하고_다음_요청에서_Hash로_저장한다() {
        final var cache = cache();
        final String key = detailKey(50L);
        final String json = JsonMapper.builder().build().writeValueAsString(DETAIL);
        redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(10));
        try {
            assertThat(cache.getDetail(50L, () -> Optional.of(DETAIL))).contains(DETAIL);
            assertThat(redisTemplate.hasKey(key)).isFalse();

            assertThat(cache.getDetail(50L, () -> Optional.of(DETAIL))).contains(DETAIL);
            assertThat(redisTemplate.opsForHash().get(key, "value")).isEqualTo(json);
        } finally {
            cache.stopRefreshExecutor();
        }
    }

    @Test
    void 백그라운드_갱신_중_무효화되면_이전_값을_다시_저장하지_않는다() throws Exception {
        final var cache = cache();
        final String key = detailKey(101L);
        final var refreshStarted = new CountDownLatch(1);
        final var finishRefresh = new CountDownLatch(1);
        try {
            cache.getDetail(101L, () -> Optional.of(DETAIL));
            markStale(key);

            assertThat(cache.getDetail(101L, () -> {
                refreshStarted.countDown();
                await(finishRefresh);
                return Optional.of(UPDATED_DETAIL);
            })).contains(DETAIL);
            await(refreshStarted);

            redisTemplate.delete(List.of(key, "product-cache-generation:{101}", lockKey(101L)));
            finishRefresh.countDown();
            awaitUnlock(101L);

            assertThat(redisTemplate.hasKey(key)).isFalse();
        } finally {
            finishRefresh.countDown();
            cache.stopRefreshExecutor();
        }
    }

    private static String detailKey(final long productId) {
        return "product:{" + productId + "}";
    }

    private static String lockKey(final long productId) {
        return "product-detail-lock:{" + productId + "}";
    }

    private static void markStale(final String key) {
        redisTemplate.opsForHash().put(key, "fetchedAtMs", "0");
    }

    private static void awaitUnlock(final long productId) throws InterruptedException {
        awaitExpiry(lockKey(productId));
    }

    private static void awaitExpiry(final String key) throws InterruptedException {
        for (int attempt = 0; attempt < 100 && Boolean.TRUE.equals(redisTemplate.hasKey(key)); attempt++) {
            Thread.sleep(10);
        }
        assertThat(redisTemplate.hasKey(key)).isFalse();
    }

    private RedisProductDetailCache cache() {
        return new RedisProductDetailCache(redisTemplate, JsonMapper.builder().build(), new ProductDetailCacheProperties(10_000, 5_000));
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
