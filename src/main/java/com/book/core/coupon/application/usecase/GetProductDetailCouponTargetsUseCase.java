package com.book.core.coupon.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.coupon.application.port.ProductCouponTargetCache;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class GetProductDetailCouponTargetsUseCase {
    private final ProductCouponTargetCache cache;
    private final GetCouponTargetsUseCase couponTargetReader;

    public Set<Long> execute(final Long productId) {
        return cache.getCouponIds(productId, () -> couponTargetReader.execute(List.of(productId)));
    }
}
