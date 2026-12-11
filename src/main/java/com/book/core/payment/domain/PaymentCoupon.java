package com.book.core.payment.domain;

import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.util.Set;

/**
 * 체크아웃에 쓸 수 있는 보유 쿠폰. maxDiscountAmount는 정률 쿠폰의 할인 상한(null이면 상한 없음), baseAmount는 주문상품 중 쿠폰 대상 상품
 * 금액의 합계, targetProductIds는 그 대상 상품 ID다.
 */
public record PaymentCoupon(
    Long id,
    CouponType type,
    BigDecimal discount,
    BigDecimal minOrderAmount,
    BigDecimal maxDiscountAmount,
    BigDecimal baseAmount,
    Set<Long> targetProductIds) {
}
