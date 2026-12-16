package com.book.core.product.infrastructure.persistence.repository;

import com.book.core.product.application.port.PendingInvalidation;
import com.book.core.product.application.port.ProductStockInvalidationRepositoryPort;
import com.book.core.product.infrastructure.persistence.entity.ProductStockInvalidation;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
class ProductStockInvalidationRepositoryAdapter implements ProductStockInvalidationRepositoryPort {
    private final ProductStockInvalidationJpaRepository jpaRepository;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(final Long productId) {
        jpaRepository.save(new ProductStockInvalidation(productId));
    }

    @Override
    public List<PendingInvalidation> findBatch() {
        return jpaRepository.findFirst200ByOrderByIdAsc().stream()
            .map((final ProductStockInvalidation entry) -> new PendingInvalidation(entry.id(), entry.productId()))
            .toList();
    }

    @Override
    public void deleteProcessed(final List<Long> ids) {
        jpaRepository.deleteAllByIdInBatch(ids);
    }
}
