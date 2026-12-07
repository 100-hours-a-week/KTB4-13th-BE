package com.book.core.product.infrastructure.cache;

import com.book.common.cache.RedisCache;
import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.ProductDetail;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

@Component
@RequiredArgsConstructor
class RedisProductDetailCache implements ProductDetailCache {
    private static final String KEY_PREFIX = "product:";
    private static final long TTL_MILLIS = 60_000L;

    private final RedisCache redisCache;

    @Override
    public Optional<ProductDetail> find(final Long productId) {
        try {
            return redisCache.get(KEY_PREFIX + productId, ProductDetail.class);
        } catch (final DataAccessResourceFailureException | QueryTimeoutException | JacksonException exception) {
            return Optional.empty();
        }
    }

    @Override
    public void store(final ProductDetail detail) {
        try {
            redisCache.set(KEY_PREFIX + detail.productId(), detail, TTL_MILLIS);
        } catch (final DataAccessResourceFailureException | QueryTimeoutException exception) {
            // The detail was already loaded from MySQL, so return it even if Redis is unavailable.
        }
    }
}
