package com.book.core.coupon.domain.enums;

import java.math.BigDecimal;
import java.math.RoundingMode;

public enum CouponType {
    NONE,
    FIXED_AMOUNT,
    PERCENT_RATE;

    /** 정률 할인액의 1원 미만은 대상 금액 합계에서 한 번 버린다. */
    public BigDecimal discountAmount(final BigDecimal discount, final BigDecimal price) {
        final BigDecimal amount = switch (this) {
            case NONE -> BigDecimal.ZERO;
            case FIXED_AMOUNT -> discount;
            case PERCENT_RATE -> price.multiply(discount).setScale(0, RoundingMode.DOWN);
        };
        return amount.min(price);
    }
}
