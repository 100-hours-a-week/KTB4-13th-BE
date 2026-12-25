package com.book.core.coupon.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.coupon.application.port.ProductCouponIdCache;
import com.book.core.coupon.application.result.CouponResult;
import java.util.List;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class GetProductDetailCouponIdsUseCase {
    private final ProductCouponIdCache cache;
    private final GetProductDetailCouponTargetsUseCase couponTargetReader;
    private final GetCouponsUseCase couponReader;

    public List<Long> execute(final Long productId) {
        return cache.getCouponIds(productId, () -> getActiveCouponIds(productId));
    }

    private List<Long> getActiveCouponIds(final Long productId) {
        return couponReader.execute(couponTargetReader.execute(productId)).stream().map(CouponResult::id).toList();
    }
}
