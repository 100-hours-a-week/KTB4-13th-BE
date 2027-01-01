package com.book.core.coupon.api.request;

import com.book.core.coupon.domain.enums.CouponType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record CreateCouponRequest(@NotBlank @Size(max = 255) String name, @NotNull CouponType type,
    @NotNull @PositiveOrZero @Digits(integer = 36, fraction = 2) BigDecimal discount, @NotNull @Positive Long maxUseCount,
    @NotNull @PositiveOrZero @Digits(integer = 36, fraction = 2) BigDecimal minOrderAmount,
    @Schema(description = "정률 쿠폰의 최대 할인 금액(양의 정수 원). 생략하면 상한이 없습니다. 정액 쿠폰에는 지정할 수 없습니다.", example = "5000") @Positive @Digits(integer = 36,
        fraction = 2) BigDecimal maxDiscountAmount,
    @NotNull @Positive Integer totalQuantity,
    @NotNull LocalDateTime startsAt, @NotNull LocalDateTime expiredAt,
    @Size(max = 1000) List<@NotNull @Positive Long> productIds, @Size(max = 100) List<@NotNull @Positive Long> categoryIds) {
}
