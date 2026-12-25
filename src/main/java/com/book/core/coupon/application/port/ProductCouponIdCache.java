package com.book.core.coupon.application.port;

import java.util.List;
import java.util.function.Supplier;

public interface ProductCouponIdCache {
    List<Long> getCouponIds(final Long productId, final Supplier<List<Long>> loader);
}
