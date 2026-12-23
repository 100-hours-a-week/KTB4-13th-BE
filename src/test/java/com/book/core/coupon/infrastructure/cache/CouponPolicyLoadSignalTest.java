package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;

class CouponPolicyLoadSignalTest {
    private static final String CACHE_KEY = "coupon:1:issue-policy";

    private final CouponPolicyLoadSignal signal = new CouponPolicyLoadSignal();

    @Test
    void 같은_캐시_키의_알림을_받으면_제한_시간_전에_깨어나고_대기를_정리한다() throws Exception {
        final long startedAt = System.nanoTime();
        final CompletableFuture<Void> waiting = CompletableFuture.runAsync(() -> signal.await(CACHE_KEY, 5_000));
        awaitWaiting(CACHE_KEY);

        signal.onMessage(message(CACHE_KEY), null);

        waiting.get(1, TimeUnit.SECONDS);
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(1));
        assertThat(signal.isWaiting(CACHE_KEY)).isFalse();
    }

    @Test
    void 알림이_없거나_다른_캐시_키의_알림이면_제한_시간까지_기다린_뒤_대기를_정리한다() {
        final long startedAt = System.nanoTime();
        final CompletableFuture<Void> waiting = CompletableFuture.runAsync(() -> signal.await(CACHE_KEY, 100));
        awaitWaiting(CACHE_KEY);

        signal.onMessage(message("coupon:2:issue-policy"), null);

        waiting.join();
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isGreaterThanOrEqualTo(Duration.ofMillis(100));
        assertThat(signal.isWaiting(CACHE_KEY)).isFalse();
    }

    @Test
    void 알림을_받은_뒤_다시_기다리면_새_알림을_기다린다() {
        final CompletableFuture<Void> first = CompletableFuture.runAsync(() -> signal.await(CACHE_KEY, 5_000));
        awaitWaiting(CACHE_KEY);
        signal.onMessage(message(CACHE_KEY), null);
        first.join();

        final long startedAt = System.nanoTime();
        signal.await(CACHE_KEY, 50);

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isGreaterThanOrEqualTo(Duration.ofMillis(50));
        assertThat(signal.isWaiting(CACHE_KEY)).isFalse();
    }

    private void awaitWaiting(final String cacheKey) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!signal.isWaiting(cacheKey) && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(signal.isWaiting(cacheKey)).isTrue();
    }

    private static DefaultMessage message(final String cacheKey) {
        return new DefaultMessage(CouponPolicyLoadSignal.CHANNEL.getBytes(StandardCharsets.UTF_8),
            cacheKey.getBytes(StandardCharsets.UTF_8));
    }
}
