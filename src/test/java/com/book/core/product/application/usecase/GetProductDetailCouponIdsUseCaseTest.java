package com.book.core.product.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetCouponsUseCase;
import com.book.core.product.application.port.ProductCouponIdsCache;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class GetProductDetailCouponIdsUseCaseTest {
    private final GetCouponTargetsUseCase targets = mock(GetCouponTargetsUseCase.class);
    private final GetCouponsUseCase coupons = mock(GetCouponsUseCase.class);
    private final ProductCouponIdsCache cache = mock(ProductCouponIdsCache.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final GetProductDetailCouponIdsUseCase useCase = new GetProductDetailCouponIdsUseCase(targets, coupons, cache, manager);

    @Test
    void 쿠폰_ID_캐시가_적중하면_DB를_조회하지_않는다() {
        when(cache.find(1L)).thenReturn(Optional.of(List.of(2L)));

        assertThat(useCase.execute(1L)).containsExactly(2L);
        verifyNoInteractions(targets, coupons, manager);
    }

    @Test
    void 캐시_미스에서_쿠폰_ID를_읽고_빈_목록도_캐싱한다() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(targets.execute(List.of(1L))).thenReturn(Set.of());
        when(coupons.execute(Set.of())).thenReturn(List.of());

        assertThat(useCase.execute(1L)).isEmpty();
        verify(cache).store(1L, List.of());
    }
}
