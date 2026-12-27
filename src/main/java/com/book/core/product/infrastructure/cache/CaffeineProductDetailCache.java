package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.ProductDetail;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
class CaffeineProductDetailCache implements ProductDetailCache {
    private static final String CACHE_NAME = "product_detail";
    private static final Duration TTL = Duration.ofSeconds(1);
    private static final long MAX_PRODUCTS = 10_000L;

    private final RedisProductDetailCache redisCache;
    private final Cache<Long, Optional<ProductDetail>> details = Caffeine.newBuilder().maximumSize(MAX_PRODUCTS).expireAfterWrite(TTL)
        .recordStats().build();

    CaffeineProductDetailCache(final RedisProductDetailCache redisCache, final MeterRegistry meterRegistry) {
        this.redisCache = redisCache;
        CaffeineCacheMetrics.monitor(meterRegistry, details, CACHE_NAME);
    }

    @Override
    public Optional<ProductDetail> getDetail(final Long productId, final Supplier<Optional<ProductDetail>> loader) {
        // 무효화는 Redis만 지웁니다. 각 서버는 바뀐 상품을 최대 1초 늦게 반영합니다.
        return details.get(productId, (final Long key) -> redisCache.getDetail(key, loader));
    }
}
