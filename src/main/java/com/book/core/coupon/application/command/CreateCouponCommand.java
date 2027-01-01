package com.book.core.coupon.application.command;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record CreateCouponCommand(String name, CouponType type, BigDecimal discount, long maxUseCount, BigDecimal minOrderAmount,
    BigDecimal maxDiscountAmount, int totalQuantity, LocalDateTime startsAt, LocalDateTime expiredAt,
    List<Long> productIds, List<Long> categoryIds) {
    public CreateCouponCommand {
        productIds = distinctIds(productIds);
        categoryIds = distinctIds(categoryIds);
    }

    private static List<Long> distinctIds(final List<Long> ids) {
        if (ids == null) {
            return List.of();
        }
        if (ids.stream().anyMatch((final Long id) -> id == null || id <= 0)) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        return ids.stream().distinct().toList();
    }
}
