package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.product.application.result.ProductDetail;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

class CaffeineProductDetailCacheTest {
    private static final long PRODUCT_ID = 20L;

    private final RedisProductDetailCache redisCache = mock(RedisProductDetailCache.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final CaffeineProductDetailCache cache = new CaffeineProductDetailCache(redisCache, meterRegistry);
    private final ProductDetail before = mock(ProductDetail.class);
    private final ProductDetail after = mock(ProductDetail.class);

    @Test
    void 저장한_상세를_재사용하고_1초_뒤_Redis를_다시_조회한다() {
        when(redisCache.getDetail(eq(PRODUCT_ID), any())).thenReturn(Optional.of(before), Optional.of(after));

        assertThat(getDetail()).containsSame(before);
        assertThat(getDetail()).containsSame(before);
        verify(redisCache, times(1)).getDetail(eq(PRODUCT_ID), any());
        assertThat(meterRegistry.get("cache.gets").tag("cache", "product_detail").tag("result", "hit").functionCounter().count())
            .isEqualTo(1.0);
        assertThat(meterRegistry.get("cache.gets").tag("cache", "product_detail").tag("result", "miss").functionCounter().count())
            .isEqualTo(1.0);

        Awaitility.await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(getDetail()).containsSame(after));
    }

    @Test
    void 없는_상품도_저장한다() {
        when(redisCache.getDetail(eq(PRODUCT_ID), any())).thenReturn(Optional.empty());

        assertThat(getDetail()).isEmpty();
        assertThat(getDetail()).isEmpty();

        verify(redisCache, times(1)).getDetail(eq(PRODUCT_ID), any());
    }

    @Test
    void 같은_상품의_동시_캐시_미스는_Redis를_한_번만_조회한다() throws Exception {
        final CountDownLatch loading = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        when(redisCache.getDetail(eq(PRODUCT_ID), any())).thenAnswer(invocation -> {
            loading.countDown();
            assertThat(finish.await(2, TimeUnit.SECONDS)).isTrue();
            return Optional.of(before);
        });
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Optional<ProductDetail>> first = executor.submit(this::getDetail);
            assertThat(loading.await(2, TimeUnit.SECONDS)).isTrue();
            final Future<Optional<ProductDetail>> second = executor.submit(this::getDetail);
            finish.countDown();

            assertThat(first.get(2, TimeUnit.SECONDS)).containsSame(before);
            assertThat(second.get(2, TimeUnit.SECONDS)).containsSame(before);
        }
        verify(redisCache, times(1)).getDetail(eq(PRODUCT_ID), any());
    }

    @Test
    void 조회에_실패하면_저장하지_않는다() {
        when(redisCache.getDetail(eq(PRODUCT_ID), any())).thenThrow(new IllegalStateException("조회 실패")).thenReturn(Optional.of(before));

        assertThatThrownBy(this::getDetail).isInstanceOf(IllegalStateException.class);
        assertThat(getDetail()).containsSame(before);
    }

    private Optional<ProductDetail> getDetail() {
        return cache.getDetail(PRODUCT_ID, Optional::empty);
    }
}
