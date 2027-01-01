package com.book.core.coupon.application.result;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CouponPriceDrop(BigDecimal before, BigDecimal after, BestCouponResult coupon, LocalDateTime expiredAt) {
}
