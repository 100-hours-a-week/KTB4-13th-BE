package com.book.core.coupon.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.coupon.application.port.CouponTargetRepositoryPort;
import com.book.core.coupon.application.port.ProductCouponTargetCache;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** 쿠폰 등록이 커밋된 뒤 직접 지정한 상품과 카테고리에 속한 상품의 대상 캐시를 지운다. */
@UseCase
@RequiredArgsConstructor
public class InvalidateProductCouponTargetsUseCase {
    private final CouponTargetRepositoryPort targets;
    private final ProductCouponTargetCache cache;

    public void execute(final List<Long> productIds, final List<Long> categoryIds) {
        final Set<Long> affected = new HashSet<>(productIds);
        if (!categoryIds.isEmpty()) {
            affected.addAll(targets.findProductIdsByCategoryIds(categoryIds));
        }
        cache.invalidate(affected);
    }
}
