package com.book.core.coupon.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.command.CreateCouponCommand;
import com.book.core.coupon.application.command.GetCouponsCommand;
import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.application.usecase.CreateCouponUseCase;
import com.book.core.coupon.application.usecase.EnqueueCouponIssueUseCase;
import com.book.core.coupon.application.usecase.GetCouponIssuePolicyUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetCouponsUseCase;
import com.book.core.coupon.application.usecase.InvalidateProductCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.IssueCouponUseCase;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.QueryTimeoutException;

class GetCouponsServiceTest {
    @Test
    void 일반_쿠폰_조회는_상품_대상을_다시_조회하지_않고_ID_목록을_전달한다() {
        final var targets = mock(GetCouponTargetsUseCase.class);
        final var coupons = mock(GetCouponsUseCase.class);
        final var service = new CouponService(targets, coupons, mock(CreateCouponUseCase.class),
            mock(InvalidateProductCouponTargetsUseCase.class), mock(IssueCouponUseCase.class), mock(GetCouponIssuePolicyUseCase.class),
            mock(EnqueueCouponIssueUseCase.class));
        final var command = new GetCouponsCommand(List.of(10L, 20L));
        final List<CouponResult> result = List.of();
        when(coupons.execute(command.couponIds())).thenReturn(result);

        assertThat(service.getCoupons(command)).isSameAs(result);
        verify(coupons).execute(command.couponIds());
        verifyNoInteractions(targets);
    }

    @Test
    void 쿠폰을_등록한_뒤_대상_상품의_캐시를_무효화한다() {
        final CreateCouponUseCase creator = mock(CreateCouponUseCase.class);
        final InvalidateProductCouponTargetsUseCase invalidator = mock(InvalidateProductCouponTargetsUseCase.class);
        final CouponService service = new CouponService(mock(GetCouponTargetsUseCase.class), mock(GetCouponsUseCase.class), creator,
            invalidator, mock(IssueCouponUseCase.class), mock(GetCouponIssuePolicyUseCase.class), mock(EnqueueCouponIssueUseCase.class));
        final LocalDateTime start = LocalDateTime.of(2026, 12, 31, 10, 0);
        final CreateCouponCommand command = new CreateCouponCommand("할인", CouponType.FIXED_AMOUNT, BigDecimal.TEN, 1L, BigDecimal.ZERO,
            null, 5, start, start.plusDays(1), List.of(1L), List.of(2L));

        service.createCoupon(command);

        final InOrder order = inOrder(creator, invalidator);
        order.verify(creator).execute(command);
        order.verify(invalidator).execute(List.of(1L), List.of(2L));
    }

    @Test
    void 쿠폰을_저장한_뒤_캐시_무효화가_실패해도_등록_결과를_반환한다() {
        final CreateCouponUseCase creator = mock(CreateCouponUseCase.class);
        final InvalidateProductCouponTargetsUseCase invalidator = mock(InvalidateProductCouponTargetsUseCase.class);
        final CouponService service = new CouponService(mock(GetCouponTargetsUseCase.class), mock(GetCouponsUseCase.class), creator,
            invalidator, mock(IssueCouponUseCase.class), mock(GetCouponIssuePolicyUseCase.class), mock(EnqueueCouponIssueUseCase.class));
        final LocalDateTime start = LocalDateTime.of(2026, 12, 31, 10, 0);
        final CreateCouponCommand command = new CreateCouponCommand("할인", CouponType.FIXED_AMOUNT, BigDecimal.TEN, 1L, BigDecimal.ZERO,
            null, 5, start, start.plusDays(1), List.of(), List.of(2L));
        final CouponResult saved =
            new CouponResult(10L, "할인", CouponType.FIXED_AMOUNT, BigDecimal.TEN, BigDecimal.ZERO, null, start.plusDays(1));
        when(creator.execute(command)).thenReturn(saved);
        doThrow(new QueryTimeoutException("DB 지연")).when(invalidator).execute(List.of(), List.of(2L));

        assertThat(service.createCoupon(command)).isEqualTo(saved);
    }
}
