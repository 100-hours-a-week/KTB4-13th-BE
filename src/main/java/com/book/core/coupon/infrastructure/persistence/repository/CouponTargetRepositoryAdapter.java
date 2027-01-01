package com.book.core.coupon.infrastructure.persistence.repository;

import com.book.core.coupon.application.port.CouponTargetRepositoryPort;
import com.book.core.coupon.domain.CouponTarget;
import com.book.core.coupon.domain.enums.CouponTargetType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.jdbc.core.simple.JdbcClient;

@Repository
@RequiredArgsConstructor
public class CouponTargetRepositoryAdapter implements CouponTargetRepositoryPort {
    private final CouponTargetJpaRepository couponTargetRepository;
    private final JdbcClient jdbc;

    @Override
    public boolean areActive(final List<Long> productIds, final List<Long> categoryIds) {
        return (productIds.isEmpty() || couponTargetRepository.countProducts(productIds) == productIds.size())
            && (categoryIds.isEmpty() || couponTargetRepository.countCategories(categoryIds) == categoryIds.size());
    }

    @Override
    public void register(
        final Long couponId,
        final LocalDateTime startsAt,
        final List<Long> productIds,
        final List<Long> categoryIds
    ) {
        if (productIds.isEmpty() && categoryIds.isEmpty()) {
            return;
        }
        jdbc.sql("INSERT INTO coupon_alert_scan (coupon_id, starts_at) VALUES (?, ?)")
            .params(couponId, startsAt).update();
        for (final Long id : productIds) {
            couponTargetRepository.save(new CouponTarget(null, couponId, CouponTargetType.PRODUCT, id));
        }
        for (final Long id : categoryIds) {
            couponTargetRepository.save(new CouponTarget(null, couponId, CouponTargetType.PRODUCT_CATEGORY, id));
        }
    }

    @Override
    public List<CouponTarget> findActiveByTargetTypeAndTargetIds(final CouponTargetType targetType, final Collection<Long> targetIds) {
        return couponTargetRepository.findByTargetTypeAndTargetIdInAndDeletedAtIsNull(targetType, targetIds);
    }

    @Override
    public List<Long> findCategoryIdsByProductIds(final Collection<Long> productIds) {
        return couponTargetRepository.findCategoryIdsByProductIds(productIds);
    }

    @Override
    public List<Long> findProductIdsByCategoryIds(final Collection<Long> categoryIds) {
        return couponTargetRepository.findProductIdsByCategoryIds(categoryIds);
    }
}
