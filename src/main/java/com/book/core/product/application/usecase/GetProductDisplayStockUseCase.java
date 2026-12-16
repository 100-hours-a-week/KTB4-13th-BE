package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.product.application.port.ProductStockCache;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class GetProductDisplayStockUseCase {
    private final ProductDisplayStockReader stockReader;
    private final ProductStockCache cache;

    public int execute(final Long productId) {
        return cache.getStock(productId, () -> stockReader.execute(productId));
    }
}
