package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetCouponsUseCase;
import com.book.core.product.application.port.ProductCouponIdsCache;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@UseCase
@RequiredArgsConstructor
public class GetProductDetailCouponIdsUseCase {
    private final GetCouponTargetsUseCase couponTargetReader;
    private final GetCouponsUseCase couponReader;
    private final ProductCouponIdsCache couponIdsCache;
    private final PlatformTransactionManager transactionManager;

    public List<Long> execute(final Long productId) {
        return couponIdsCache.find(productId).orElseGet(() -> loadAndCacheCouponIds(productId));
    }

    private List<Long> loadAndCacheCouponIds(final Long productId) {
        final var transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        final var couponIds = transaction.execute((final TransactionStatus status) -> {
            final var targets = couponTargetReader.execute(List.of(productId));
            return couponReader.execute(targets).stream().map(CouponResult::id).toList();
        });
        couponIdsCache.store(productId, couponIds);
        return couponIds;
    }
}
