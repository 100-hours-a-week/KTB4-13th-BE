package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

class CaffeineProductCouponIdCacheTest {
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final CaffeineProductCouponIdCache cache = new CaffeineProductCouponIdCache(meterRegistry);

    @Test
    void 저장한_쿠폰_ID를_재사용하고_1초_뒤_원본을_다시_조회한다() {
        assertThat(cache.getCouponIds(20L, () -> List.of(7L))).containsExactly(7L);
        assertThat(cache.getCouponIds(20L, () -> List.of(8L))).containsExactly(7L);
        assertThat(meterRegistry.get("cache.gets").tag("cache", "product_coupon_ids").tag("result", "hit").functionCounter().count())
            .isEqualTo(1.0);
        assertThat(meterRegistry.get("cache.gets").tag("cache", "product_coupon_ids").tag("result", "miss").functionCounter().count())
            .isEqualTo(1.0);

        Awaitility.await().atMost(Duration.ofSeconds(3))
            .untilAsserted(() -> assertThat(cache.getCouponIds(20L, () -> List.of(8L))).containsExactly(8L));
    }

    @Test
    void 같은_상품의_동시_캐시_미스는_원본을_한_번만_조회한다() throws Exception {
        final AtomicInteger loads = new AtomicInteger();
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<List<Long>> first = executor.submit(() -> cache.getCouponIds(20L, () -> {
                loads.incrementAndGet();
                loading.countDown();
                await(finish);
                return List.of(7L);
            }));
            assertThat(loading.await(2, TimeUnit.SECONDS)).isTrue();
            final Future<List<Long>> second = executor.submit(() -> cache.getCouponIds(20L, () -> {
                loads.incrementAndGet();
                return List.of(8L);
            }));
            finish.countDown();

            assertThat(first.get(2, TimeUnit.SECONDS)).containsExactly(7L);
            assertThat(second.get(2, TimeUnit.SECONDS)).containsExactly(7L);
        }
        assertThat(loads).hasValue(1);
    }

    @Test
    void 원본_조회에_실패하면_저장하지_않는다() {
        assertThatThrownBy(() -> cache.getCouponIds(20L, () -> {
            throw new IllegalStateException("조회 실패");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(cache.getCouponIds(20L, () -> List.of(7L))).containsExactly(7L);
    }

    private void await(final CountDownLatch latch) {
        try {
            latch.await(2, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
