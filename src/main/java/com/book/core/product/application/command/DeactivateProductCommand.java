package com.book.core.product.application.command;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;

public record DeactivateProductCommand(Long productId) {
    public DeactivateProductCommand {
        if (productId == null || productId <= 0) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
    }
}
