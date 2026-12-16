package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.CountDownLatch;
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

class RedisProductStockCacheTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisProductStockCache cache = new RedisProductStockCache(redis, JsonMapper.builder().build());

    @Test
    void 캐시_값을_읽지_못하면_키를_삭제하고_원본을_반환한다() {
        lookupReturns("H{broken");

        assertThat(cache.getStock(20L, () -> 7)).isEqualTo(7);

        verify(redis).delete("product-stock:{20}");
    }

    @Test
    void 읽지_못한_키의_삭제에_실패해도_원본을_반환한다() {
        lookupReturns("H{broken");
        when(redis.delete("product-stock:{20}")).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getStock(20L, () -> 7)).isEqualTo(7);
    }

    @Test
    void Redis_조회에_실패하면_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any()))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getStock(20L, () -> 7)).isEqualTo(7);
    }

    @Test
    void Redis_저장에_실패해도_원본을_반환한다() {
        lookupReturns("Mgeneration");
        when(redis.execute(script(Long.class), anyList(), any(), any(), any()))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getStock(20L, () -> 7)).isEqualTo(7);
    }

    @Test
    void 같은_상품의_동시_캐시_미스는_원본을_한_번만_조회한다() throws Exception {
        lookupReturns("Mgeneration");
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Integer> first = executor.submit(() -> cache.getStock(20L, () -> {
                loads.incrementAndGet();
                loading.countDown();
                await(finish);
                return 7;
            }));
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
            final Thread[] waiting = new Thread[1];
            final CountDownLatch started = new CountDownLatch(1);
            final Future<Integer> second = executor.submit(() -> {
                waiting[0] = Thread.currentThread();
                started.countDown();
                return cache.getStock(20L, loads::incrementAndGet);
            });
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            Awaitility.await().until(() -> waiting[0].getState() == Thread.State.WAITING);
            finish.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(7);
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(7);
        } finally {
            finish.countDown();
        }
        assertThat(loads).hasValue(1);
    }

    private static void await(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void lookupReturns(final String lookup) {
        when(redis.execute(script(String.class), anyList(), any(), any(), any())).thenReturn(lookup);
    }

    private static <T> RedisScript<T> script(final Class<T> resultType) {
        return argThat(script -> script != null && resultType.equals(script.getResultType()));
    }
}
