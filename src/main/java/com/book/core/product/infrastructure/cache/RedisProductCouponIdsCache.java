package com.book.core.product.infrastructure.cache;

import com.book.common.cache.RedisCache;
import com.book.core.product.application.port.ProductCouponIdsCache;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

@Component
@RequiredArgsConstructor
class RedisProductCouponIdsCache implements ProductCouponIdsCache {
    private static final String KEY_PREFIX = "product-coupon-ids:";
    private static final long TTL_MILLIS = 10_000L;

    private final RedisCache redisCache;

    @Override
    public Optional<List<Long>> find(final Long productId) {
        try {
            return redisCache.get(KEY_PREFIX + productId, Long[].class).map(List::of);
        } catch (final DataAccessResourceFailureException | QueryTimeoutException | JacksonException exception) {
            return Optional.empty();
        }
    }

    @Override
    public void store(final Long productId, final List<Long> couponIds) {
        try {
            redisCache.set(KEY_PREFIX + productId, couponIds, TTL_MILLIS);
        } catch (final DataAccessResourceFailureException | QueryTimeoutException exception) {
            // The MySQL result is still available when Redis cannot be written.
        }
    }
}
