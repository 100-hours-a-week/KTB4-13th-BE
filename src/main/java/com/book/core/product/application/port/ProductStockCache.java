package com.book.core.product.application.port;

import java.util.function.IntSupplier;

public interface ProductStockCache {
    int getStock(Long productId, IntSupplier loader);

    void invalidateStock(Long productId);
}
