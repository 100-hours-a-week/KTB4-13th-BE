package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.product.application.port.ProductCacheInvalidator;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class InvalidateProductCacheUseCase {
    private final ProductCacheInvalidator cacheInvalidator;

    public void execute(final Long productId) {
        cacheInvalidator.invalidate(productId);
    }
}
