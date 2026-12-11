package com.book.core.coupon.application.usecase;

import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.domain.Coupon;
import java.math.BigDecimal;

record CouponPriceCandidate(Coupon coupon, BigDecimal discountAmount, boolean owned) {
    BestCouponResult toResult() {
        return new BestCouponResult(coupon.id(), coupon.name(), discountAmount, owned);
    }
}
