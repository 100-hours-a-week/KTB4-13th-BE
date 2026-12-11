package com.book.core.product.application.port;

import java.util.List;
import java.util.Optional;

public interface ProductCouponIdsCache {
    Optional<List<Long>> find(Long productId);

    void store(Long productId, List<Long> couponIds);
}
