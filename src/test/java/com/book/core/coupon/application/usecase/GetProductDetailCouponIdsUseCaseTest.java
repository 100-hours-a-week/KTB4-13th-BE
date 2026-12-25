package com.book.core.coupon.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.port.ProductCouponIdCache;
import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class GetProductDetailCouponIdsUseCaseTest {
    private final GetProductDetailCouponTargetsUseCase couponTargetReader = mock(GetProductDetailCouponTargetsUseCase.class);
    private final GetCouponsUseCase couponReader = mock(GetCouponsUseCase.class);

    @Test
    void 캐시_미스면_대상_쿠폰_중_삭제되지_않은_쿠폰만_반환한다() {
        final ProductCouponIdCache missingCache = (final Long productId, final Supplier<List<Long>> loader) -> loader.get();
        when(couponTargetReader.execute(20L)).thenReturn(Set.of(10L, 11L));
        when(couponReader.execute(Set.of(10L, 11L))).thenReturn(List.of(new CouponResult(10L, "상품 쿠폰", CouponType.PERCENT_RATE,
            new BigDecimal("0.10"), BigDecimal.TEN, null, LocalDateTime.of(2026, 10, 12, 9, 0))));

        assertThat(new GetProductDetailCouponIdsUseCase(missingCache, couponTargetReader, couponReader).execute(20L)).containsExactly(10L);
    }

    @Test
    void 캐시_적중이면_원본을_조회하지_않는다() {
        final ProductCouponIdCache hitCache = (final Long productId, final Supplier<List<Long>> loader) -> List.of(10L);

        assertThat(new GetProductDetailCouponIdsUseCase(hitCache, couponTargetReader, couponReader).execute(20L)).containsExactly(10L);

        verifyNoInteractions(couponTargetReader, couponReader);
    }
}
