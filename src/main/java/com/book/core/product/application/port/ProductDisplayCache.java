package com.book.core.product.application.port;

import com.book.core.product.application.result.ProductDetail;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public interface ProductDisplayCache {
    ProductDetail getDetail(Long productId, Supplier<ProductDetail> loader);

    int getStock(Long productId, IntSupplier loader);

    void invalidateStock(Long productId);

    void beginInvalidation(Long productId, String token);

    void finishInvalidation(Long productId, String token);
}
