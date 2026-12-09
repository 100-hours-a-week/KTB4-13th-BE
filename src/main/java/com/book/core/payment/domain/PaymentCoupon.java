package com.book.core.payment.domain;

import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;

/** 체크아웃에 쓸 수 있는 보유 쿠폰. baseAmount는 주문상품 중 쿠폰 대상 상품 금액의 합계다. */
public record PaymentCoupon(Long id, CouponType type, BigDecimal discount, BigDecimal minOrderAmount, BigDecimal baseAmount) {
}
