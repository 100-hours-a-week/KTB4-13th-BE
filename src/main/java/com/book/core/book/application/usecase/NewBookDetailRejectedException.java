package com.book.core.book.application.usecase;

import com.book.core.book.application.port.NewBookCollectorException;
import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public final class NewBookDetailRejectedException extends RuntimeException {
    private final int callCount;

    NewBookDetailRejectedException(final NewBookCollectorException cause, final int callCount) {
        super(cause.getMessage(), cause);
        this.callCount = callCount;
    }

    @Override
    public NewBookCollectorException getCause() {
        return (NewBookCollectorException) super.getCause();
    }
}
