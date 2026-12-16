package com.book.core.product.application.port;

import java.util.List;

public interface ProductStockInvalidationRepositoryPort {
    void enqueue(final Long productId);

    List<PendingInvalidation> findBatch();

    void deleteProcessed(final List<Long> ids);
}
