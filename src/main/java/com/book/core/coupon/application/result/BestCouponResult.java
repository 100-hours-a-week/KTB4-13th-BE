package com.book.core.coupon.application.result;

import java.math.BigDecimal;

public record BestCouponResult(Long couponId, String couponName, BigDecimal discountAmount, boolean owned) {
}
