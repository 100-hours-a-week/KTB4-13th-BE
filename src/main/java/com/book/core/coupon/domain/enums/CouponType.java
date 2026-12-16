package com.book.core.coupon.domain.enums;

import java.math.BigDecimal;
import java.math.RoundingMode;

public enum CouponType {
    NONE,
    FIXED_AMOUNT,
    PERCENT_RATE;

    /**
     * 정률 할인액의 1원 미만은 대상 금액 합계에서 한 번 버린다. 정률 할인액은 최대 할인 금액이 있으면 그 금액을 넘지 않고, 모든 할인액은 대상 금액을 넘지 않는다. 최대
     * 할인 금액이 null이면 상한이 없다.
     */
    public BigDecimal discountAmount(final BigDecimal discount, final BigDecimal price, final BigDecimal maxDiscountAmount) {
        final BigDecimal amount = switch (this) {
            case NONE -> BigDecimal.ZERO;
            case FIXED_AMOUNT -> discount;
            case PERCENT_RATE -> {
                final BigDecimal rateAmount = price.multiply(discount).setScale(0, RoundingMode.DOWN);
                yield maxDiscountAmount == null ? rateAmount : rateAmount.min(maxDiscountAmount);
            }
        };
        return amount.min(price);
    }
}
