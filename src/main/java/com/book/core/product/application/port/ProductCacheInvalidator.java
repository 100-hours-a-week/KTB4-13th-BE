package com.book.core.product.application.port;

public interface ProductCacheInvalidator {
    void beginInvalidation(final Long productId, final String token);

    void finishInvalidation(final Long productId, final String token);
}
