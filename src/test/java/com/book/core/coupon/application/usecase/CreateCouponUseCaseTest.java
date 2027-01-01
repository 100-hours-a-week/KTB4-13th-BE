package com.book.core.coupon.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import com.book.common.exception.CoreException;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.command.CreateCouponCommand;
import com.book.core.coupon.application.port.CouponRepositoryPort;
import com.book.core.coupon.application.port.CouponStockPort;
import com.book.core.coupon.application.port.CouponTargetRepositoryPort;
import com.book.core.coupon.domain.Coupon;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class CreateCouponUseCaseTest {
    private final CouponRepositoryPort couponRepository = mock(CouponRepositoryPort.class);
    private final CouponStockPort couponStockPort = mock(CouponStockPort.class);
    private final CouponTargetRepositoryPort targets = mock(CouponTargetRepositoryPort.class);
    private final CreateCouponUseCase useCase = new CreateCouponUseCase(couponRepository, couponStockPort, targets);

    @Test
    void 삭제한_대상을_지정하면_쿠폰과_재고를_생성하지_않는다() {
        final LocalDateTime start = LocalDateTime.now();
        final CreateCouponCommand command = new CreateCouponCommand("대상 검증", CouponType.FIXED_AMOUNT, BigDecimal.ONE, 1L,
            BigDecimal.ZERO, null, 5, start, start.plusDays(1), List.of(), List.of(9L));
        when(targets.areActive(List.of(), List.of(9L))).thenReturn(false);
        assertThatThrownBy(() -> useCase.execute(command)).isInstanceOf(CoreException.class);
        verifyNoInteractions(couponRepository, couponStockPort);
    }

    @Test
    void 저장한_쿠폰의_발급_수량을_재고로_초기화한다() {
        final LocalDateTime startsAt = LocalDateTime.now();
        final LocalDateTime expiredAt = startsAt.plusDays(7);
        final var savedCoupon =
            new Coupon(10L, "신규 쿠폰", CouponType.FIXED_AMOUNT, BigDecimal.TEN, 2L, BigDecimal.ZERO, null, expiredAt, 5, 0, startsAt);
        when(couponRepository.save(any(Coupon.class))).thenReturn(savedCoupon);
        final var command =
            new CreateCouponCommand("신규 쿠폰", CouponType.FIXED_AMOUNT, BigDecimal.TEN, 2L, BigDecimal.ZERO, null, 5, startsAt, expiredAt,
                List.of(1L, 1L), List.of(2L, 2L));
        when(targets.areActive(List.of(1L), List.of(2L))).thenReturn(true);

        final var result = useCase.execute(command);

        assertThat(result.id()).isEqualTo(10L);
        verify(targets).register(10L, startsAt, List.of(1L), List.of(2L));
        verify(couponStockPort).initialize(10L, 5);
    }
}
