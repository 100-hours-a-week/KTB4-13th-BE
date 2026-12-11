package com.book.core.coupon.api.response;

import com.book.core.coupon.domain.enums.CouponType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CouponResponse(Long id, String name, CouponType type, BigDecimal discount, BigDecimal minOrderAmount,
    @Schema(description = "정률 쿠폰의 최대 할인 금액(원). null이면 상한이 없습니다.") BigDecimal maxDiscountAmount, LocalDateTime expiredAt) {
}
