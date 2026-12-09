package com.book.core.product.application.result;

import com.book.core.coupon.application.result.BestCouponResult;
import java.math.BigDecimal;

public record ProductCouponPriceResult(
    BigDecimal discountedPrice,
    BigDecimal couponAppliedPrice,
    BigDecimal discountAmount,
    Long couponId,
    String couponName,
    Boolean owned) {
    public static ProductCouponPriceResult of(final BigDecimal discountedPrice, final BestCouponResult coupon) {
        return new ProductCouponPriceResult(discountedPrice, discountedPrice.subtract(coupon.discountAmount()), coupon.discountAmount(),
            coupon.couponId(), coupon.couponName(), coupon.owned());
    }

    public static ProductCouponPriceResult withoutCoupon(final BigDecimal discountedPrice) {
        return new ProductCouponPriceResult(discountedPrice, discountedPrice, BigDecimal.ZERO, null, null, null);
    }
}
