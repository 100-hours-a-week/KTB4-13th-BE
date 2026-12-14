package com.book.core.product.application.command;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;

/** userId가 null이면 비로그인 사용자다. */
public record GetProductCouponPriceCommand(Long productId, Long userId) {
    public GetProductCouponPriceCommand {
        if (productId == null || productId <= 0) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
    }
}
