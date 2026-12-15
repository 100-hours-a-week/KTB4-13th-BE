package com.book.core.book.application.command;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;

public record DeactivateBookCommand(Long bookId) {
    public DeactivateBookCommand {
        if (bookId == null || bookId <= 0) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
    }
}
