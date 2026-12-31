package com.book.core.coupon.application.port;

import com.book.core.coupon.domain.CouponTarget;
import com.book.core.coupon.domain.enums.CouponTargetType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface CouponTargetRepositoryPort {
    boolean areActive(final List<Long> productIds, final List<Long> categoryIds);

    void register(
        final Long couponId,
        final LocalDateTime startsAt,
        final List<Long> productIds,
        final List<Long> categoryIds
    );

    List<CouponTarget> findActiveByTargetTypeAndTargetIds(final CouponTargetType targetType, final Collection<Long> targetIds);

    List<Long> findCategoryIdsByProductIds(final Collection<Long> productIds);

    List<Long> findProductIdsByCategoryIds(final Collection<Long> categoryIds);
}
