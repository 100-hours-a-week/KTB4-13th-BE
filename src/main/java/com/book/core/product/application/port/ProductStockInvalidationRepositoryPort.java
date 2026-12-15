package com.book.core.product.application.port;

import java.util.List;

public interface ProductStockInvalidationRepositoryPort {
    void enqueue(Long productId);

    List<PendingInvalidation> findBatch();

    void deleteProcessed(List<Long> ids);

    record PendingInvalidation(Long id, Long productId) {
    }
}
