package com.book.core.product.infrastructure.persistence.repository;

import com.book.core.product.infrastructure.persistence.entity.ProductStockInvalidation;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProductStockInvalidationJpaRepository extends JpaRepository<ProductStockInvalidation, Long> {
    List<ProductStockInvalidation> findFirst200ByOrderByIdAsc();
}
