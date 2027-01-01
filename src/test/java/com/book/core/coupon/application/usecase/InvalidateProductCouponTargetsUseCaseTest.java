package com.book.core.coupon.application.usecase;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.port.CouponTargetRepositoryPort;
import com.book.core.coupon.application.port.ProductCouponTargetCache;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InvalidateProductCouponTargetsUseCaseTest {
    private final CouponTargetRepositoryPort targets = mock(CouponTargetRepositoryPort.class);
    private final ProductCouponTargetCache cache = mock(ProductCouponTargetCache.class);

    @Test
    void 직접_지정한_상품과_카테고리_소속_상품을_합쳐_무효화한다() {
        when(targets.findProductIdsByCategoryIds(List.of(9L))).thenReturn(List.of(2L, 3L));

        new InvalidateProductCouponTargetsUseCase(targets, cache).execute(List.of(1L, 2L), List.of(9L));

        verify(cache).invalidate(Set.of(1L, 2L, 3L));
    }
}
