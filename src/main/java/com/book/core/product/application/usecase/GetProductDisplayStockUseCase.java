package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductInventoryRepositoryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class GetProductDisplayStockUseCase {
    private final ProductInventoryRepositoryPort productInventory;

    @Transactional(readOnly = true)
    public int execute(final Long productId) {
        return productInventory.findAvailableQuantityForActiveProduct(productId)
            .orElseThrow(() -> new CoreException(ErrorCode.PRODUCT_NOT_FOUND));
    }
}
