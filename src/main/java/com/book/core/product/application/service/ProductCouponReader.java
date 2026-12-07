package com.book.core.product.application.service;

import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetCouponsUseCase;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProductCouponReader {
    public static final String CACHE_NAME = "product-coupon-ids";

    private final GetCouponTargetsUseCase couponTargetReader;
    private final GetCouponsUseCase couponReader;

    @Cacheable(cacheNames = CACHE_NAME, cacheManager = "productCouponCacheManager")
    public List<Long> getCouponIds(final Long productId) {
        final var couponIds = couponTargetReader.execute(List.of(productId));
        return couponReader.execute(couponIds).stream().map(CouponResult::id).toList();
    }
}
