package com.book.core.product.application.port;

import com.book.core.product.application.result.ProductDetail;
import java.util.Optional;

public interface ProductDetailCache {
    Optional<ProductDetail> find(final Long productId);

    void store(final ProductDetail detail);
}
