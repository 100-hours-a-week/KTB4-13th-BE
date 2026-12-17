package com.book.core.product.application.port;

public interface ProductCacheInvalidator {
    void invalidate(final Long productId);

    void invalidatePopularityList();
}
