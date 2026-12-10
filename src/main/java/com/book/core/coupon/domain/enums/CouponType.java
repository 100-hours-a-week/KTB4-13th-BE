package com.book.core.coupon.domain.enums;

import java.math.BigDecimal;

public enum CouponType {
    NONE,
    FIXED_AMOUNT,
    PERCENT_RATE;

    public BigDecimal discountAmount(final BigDecimal discount, final BigDecimal price) {
        return switch (this) {
            case NONE -> BigDecimal.ZERO;
            case FIXED_AMOUNT -> discount;
            case PERCENT_RATE -> price.multiply(discount);
        };
    }
}
