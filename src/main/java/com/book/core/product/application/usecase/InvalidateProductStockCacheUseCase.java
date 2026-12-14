package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.product.application.port.ProductDisplayCache;
import com.book.core.product.application.port.ProductStockInvalidationRepositoryPort;
import com.book.core.product.application.port.ProductStockInvalidationRepositoryPort.PendingInvalidation;
import java.util.List;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class InvalidateProductStockCacheUseCase {
    private final ProductDisplayCache cache;
    private final ProductStockInvalidationRepositoryPort invalidations;

    public void execute() {
        final List<PendingInvalidation> batch = invalidations.findBatch();
        if (batch.isEmpty()) {
            return;
        }
        batch.stream().map(PendingInvalidation::productId).distinct().forEach(cache::invalidateStock);
        invalidations.deleteProcessed(batch.stream().map(PendingInvalidation::id).toList());
    }
}
