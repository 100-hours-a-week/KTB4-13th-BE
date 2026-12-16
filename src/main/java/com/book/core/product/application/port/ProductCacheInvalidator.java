package com.book.core.product.application.port;

public interface ProductCacheInvalidator {
    void beginInvalidation(Long productId, String token);

    void finishInvalidation(Long productId, String token);
}
