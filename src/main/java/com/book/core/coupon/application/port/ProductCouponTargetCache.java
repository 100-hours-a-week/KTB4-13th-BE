package com.book.core.coupon.application.port;

import java.util.Collection;
import java.util.Set;
import java.util.function.Supplier;

public interface ProductCouponTargetCache {
    Set<Long> getCouponIds(Long productId, Supplier<Set<Long>> loader);

    void invalidate(Collection<Long> productIds);
}
