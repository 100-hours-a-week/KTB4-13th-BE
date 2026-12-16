package com.book.core.product.application.port;

import com.book.core.product.application.result.ProductDetail;
import java.util.Optional;
import java.util.function.Supplier;

public interface ProductDetailCache {
    Optional<ProductDetail> getDetail(Long productId, Supplier<Optional<ProductDetail>> loader);
}
