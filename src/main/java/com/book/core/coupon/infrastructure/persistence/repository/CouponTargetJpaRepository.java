package com.book.core.coupon.infrastructure.persistence.repository;

import com.book.core.coupon.domain.CouponTarget;
import com.book.core.coupon.domain.enums.CouponTargetType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CouponTargetJpaRepository extends JpaRepository<CouponTarget, Long> {
    @Query("select count(p) from Product p join p.book b where p.id in :ids and p.deletedAt is null and b.deletedAt is null")
    long countProducts(final Collection<Long> ids);

    @Query("select count(c) from Category c where c.id in :ids and c.deletedAt is null")
    long countCategories(final Collection<Long> ids);

    List<CouponTarget> findByTargetTypeAndTargetIdInAndDeletedAtIsNull(final CouponTargetType targetType, final Collection<Long> targetIds);

    @Query("""
        SELECT productCategory.category.id FROM ProductCategory productCategory
        WHERE productCategory.product.id IN :productIds AND productCategory.deletedAt IS NULL
        """)
    List<Long> findCategoryIdsByProductIds(final Collection<Long> productIds);

    @Query("""
        SELECT DISTINCT productCategory.product.id FROM ProductCategory productCategory
        WHERE productCategory.category.id IN :categoryIds AND productCategory.deletedAt IS NULL
        """)
    List<Long> findProductIdsByCategoryIds(final Collection<Long> categoryIds);
}
