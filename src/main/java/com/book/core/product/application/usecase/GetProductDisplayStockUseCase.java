package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductInventoryRepositoryPort;
import com.book.core.product.application.port.ProductStockCache;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@UseCase
@RequiredArgsConstructor
public class GetProductDisplayStockUseCase {
    private final ProductInventoryRepositoryPort productInventory;
    private final ProductStockCache cache;
    private final PlatformTransactionManager transactionManager;

    public int execute(final Long productId) {
        return cache.getStock(productId, () -> loadAvailableQuantity(productId));
    }

    private int loadAvailableQuantity(final Long productId) {
        final TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        return transaction.execute((final TransactionStatus status) -> productInventory.findAvailableQuantityForActiveProduct(productId)
            .orElseThrow(() -> new CoreException(ErrorCode.PRODUCT_NOT_FOUND)));
    }
}
