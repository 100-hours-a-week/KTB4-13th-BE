package com.book.core.coupon.infrastructure.cache;

import com.book.core.coupon.application.port.ProductCouponIdCache;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
class CaffeineProductCouponIdCache implements ProductCouponIdCache {
    private static final String CACHE_NAME = "product_coupon_ids";
    private static final Duration TTL = Duration.ofSeconds(1);
    private static final long MAX_PRODUCTS = 10_000L;

    private final Cache<Long, List<Long>> couponIds = Caffeine.newBuilder().maximumSize(MAX_PRODUCTS).expireAfterWrite(TTL)
        .recordStats().build();

    CaffeineProductCouponIdCache(final MeterRegistry meterRegistry) {
        CaffeineCacheMetrics.monitor(meterRegistry, couponIds, CACHE_NAME);
    }

    @Override
    public List<Long> getCouponIds(final Long productId, final Supplier<List<Long>> loader) {
        // 같은 상품의 동시 캐시 미스는 원본을 한 번만 조회합니다.
        return couponIds.get(productId, (final Long key) -> loader.get());
    }
}
