package com.book.core.cancel.domain;

import java.math.BigDecimal;

/**
 * 부분 취소 금액을 결제금·포인트·쿠폰으로 배분한다. remainCouponTargetAmount는 이번 취소 전 남은 쿠폰 대상 상품 금액이고,
 * couponTargetItem은 취소하는 주문상품이 결제 시점의 쿠폰 대상인지 여부다.
 */
public record CancelAmount(BigDecimal cancelAmount, BigDecimal remainCouponTargetAmount, boolean couponTargetItem,
    BigDecimal cancellablePaidAmount, BigDecimal cancellablePointAmount, BigDecimal cancellableCouponAmount, BigDecimal minOrderAmount) {

    public BigDecimal paidAmount() {
        return cancelAmount.subtract(couponAmount()).min(cancellablePaidAmount);
    }

    public BigDecimal couponAmount() {
        if (isBrokenCoupon()) {
            return cancelAmount.min(cancellableCouponAmount);
        }
        return BigDecimal.ZERO;
    }

    public BigDecimal pointAmount() {
        return cancelAmount.subtract(couponAmount()).subtract(paidAmount()).min(cancellablePointAmount);
    }

    public boolean isRestoreCoupon() {
        return remainCouponTargetAmount.compareTo(minOrderAmount) > 0 && isBrokenCoupon();
    }

    private boolean isBrokenCoupon() {
        return couponTargetItem && remainCouponTargetAmount.subtract(cancelAmount).compareTo(minOrderAmount) < 0;
    }
}
