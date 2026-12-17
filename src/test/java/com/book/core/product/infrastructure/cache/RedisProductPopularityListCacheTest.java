package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.product.application.result.GetProductItemResult;
import com.book.core.product.application.result.GetProductsResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import tools.jackson.databind.json.JsonMapper;

class RedisProductPopularityListCacheTest {
    private static final GetProductsResult RESULT = GetProductsResult.of(
        List.of(new GetProductItemResult(10L, "상품 10", "thumb.jpg", "작가", new BigDecimal("20000"), new BigDecimal("18000"), 0L, 0L,
            BigDecimal.ZERO)),
        "next-token");
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisProductPopularityListCache cache = new RedisProductPopularityListCache(redis, JsonMapper.builder().build());

    @Test
    void 캐시_값을_읽지_못하면_키를_삭제하고_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn("H{broken");

        assertThat(cache.getFirstPage(7L, 20, () -> RESULT)).isEqualTo(RESULT);

        verify(redis).delete("product-popularity-list:{product-popularity}:7:20");
    }

    @Test
    void 읽지_못한_키의_삭제에_실패해도_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn("H{broken");
        when(redis.delete("product-popularity-list:{product-popularity}:all:20"))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getFirstPage(null, 20, () -> RESULT)).isEqualTo(RESULT);
    }

    @Test
    void Redis_조회에_실패하면_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getFirstPage(null, 20, () -> RESULT)).isEqualTo(RESULT);
    }

    @Test
    void Redis_저장에_실패해도_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn("Mgeneration");
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any()))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getFirstPage(null, 20, () -> RESULT)).isEqualTo(RESULT);
    }

    @Test
    void 같은_조건의_동시_캐시_미스는_원본을_한_번만_조회한다() throws Exception {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn("Mgeneration");
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        try (final ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<GetProductsResult> first = executor.submit(() -> cache.getFirstPage(7L, 20, () -> {
                loads.incrementAndGet();
                loading.countDown();
                await(finish);
                return RESULT;
            }));
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
            final Thread[] waiting = new Thread[1];
            final CountDownLatch started = new CountDownLatch(1);
            final Future<GetProductsResult> second = executor.submit(() -> {
                waiting[0] = Thread.currentThread();
                started.countDown();
                return cache.getFirstPage(7L, 20, () -> {
                    loads.incrementAndGet();
                    return RESULT;
                });
            });
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            Awaitility.await().until(() -> waiting[0].getState() == Thread.State.TIMED_WAITING);
            finish.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(RESULT);
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(RESULT);
        } finally {
            finish.countDown();
        }
        assertThat(loads).hasValue(1);
    }

    @Test
    void 원본_조회가_실패하면_대기자에게_예외를_전파하고_다음_요청은_다시_조회한다() throws Exception {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn("Mgeneration");
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        try (final ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<GetProductsResult> first = executor.submit(() -> cache.getFirstPage(null, 20, () -> {
                loads.incrementAndGet();
                loading.countDown();
                await(finish);
                throw new IllegalStateException("DB 오류");
            }));
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
            final Thread[] waiting = new Thread[1];
            final CountDownLatch started = new CountDownLatch(1);
            final Future<GetProductsResult> second = executor.submit(() -> {
                waiting[0] = Thread.currentThread();
                started.countDown();
                return cache.getFirstPage(null, 20, () -> {
                    loads.incrementAndGet();
                    return RESULT;
                });
            });
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            Awaitility.await().until(() -> waiting[0].getState() == Thread.State.TIMED_WAITING);
            finish.countDown();

            assertThatThrownBy(() -> first.get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        } finally {
            finish.countDown();
        }

        assertThat(loads).hasValue(1);
        assertThat(cache.getFirstPage(null, 20, () -> {
            loads.incrementAndGet();
            return RESULT;
        })).isEqualTo(RESULT);
        assertThat(loads).hasValue(2);
    }

    @Test
    void 세대가_바뀐_동시_미스는_기존_로드에_합류하지_않고_새로_조회한다() throws Exception {
        when(redis.execute(any(RedisScript.class), anyList(), any())).thenReturn("Mgen-1", "Mgen-1", "Mgen-2", "Mgen-2");
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        final GetProductsResult refreshed = GetProductsResult.of(List.of(), null);
        try (final ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<GetProductsResult> first = executor.submit(() -> cache.getFirstPage(null, 20, () -> {
                loads.incrementAndGet();
                loading.countDown();
                await(finish);
                return RESULT;
            }));
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();

            final GetProductsResult nextGeneration = cache.getFirstPage(null, 20, () -> {
                loads.incrementAndGet();
                return refreshed;
            });
            assertThat(nextGeneration).isEqualTo(refreshed);
            finish.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(RESULT);
        } finally {
            finish.countDown();
        }
        assertThat(loads).hasValue(2);
    }

    @Test
    void 로드_대기_시간이_초과하면_원본을_직접_조회한다() {
        final CompletableFuture<GetProductsResult> stuck = new CompletableFuture<>();

        assertThat(cache.awaitLoad(null, 20, stuck, () -> RESULT, 30L)).isEqualTo(RESULT);
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
