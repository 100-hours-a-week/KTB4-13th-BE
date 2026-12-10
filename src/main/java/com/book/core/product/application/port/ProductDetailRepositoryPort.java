package com.book.core.product.application.port;

import com.book.core.product.application.result.ProductDetail;
import java.util.Optional;

public interface ProductDetailRepositoryPort {
    Optional<ProductDetail> findActiveDetail(final Long productId);

    Optional<Long> findProductIdByBookId(final Long bookId);
}
