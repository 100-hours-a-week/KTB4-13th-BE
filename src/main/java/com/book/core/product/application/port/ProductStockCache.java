package com.book.core.product.application.port;

import java.util.function.IntSupplier;

public interface ProductStockCache {
    int getStock(final Long productId, final IntSupplier loader);

    void invalidateStock(final Long productId);
}
