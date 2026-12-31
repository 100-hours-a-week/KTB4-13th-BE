package com.book.core.notification.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.usecase.GetBestCouponUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.notification.application.result.PriceAlertFailure;
import com.book.core.notification.application.result.PriceAlertJob;
import com.book.core.notification.application.usecase.CreateNotificationUseCase;
import com.book.core.notification.application.usecase.PriceAlertJobUseCase;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PriceAlertServiceTest {
    private final PriceAlertJobUseCase jobs = mock(PriceAlertJobUseCase.class);
    private final GetProductDetailUseCase products = mock(GetProductDetailUseCase.class);
    private final GetCouponTargetsUseCase targets = mock(GetCouponTargetsUseCase.class);
    private final GetBestCouponUseCase prices = mock(GetBestCouponUseCase.class);
    private final CreateNotificationUseCase notifications = mock(CreateNotificationUseCase.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-31T10:00:00Z"), ZoneOffset.UTC);
    private final PriceAlertService service =
        new PriceAlertService(jobs, products, targets, prices, notifications, metrics, clock);
    private final LocalDateTime now = LocalDateTime.now(clock);

    @Test
    void 대상_조회는_남은_페이지를_모두_읽고_발송하지_않는다() {
        when(jobs.discoverPage(now)).thenReturn(true, true, false);

        service.discover();

        verify(jobs, times(3)).discoverPage(now);
        verify(jobs, never()).due(any());
    }

    @Test
    void 같은_묶음에서는_상품별_쿠폰을_한_번만_읽고_재고는_회원마다_확인한다() {
        final PriceAlertJob first = new PriceAlertJob(1L, now, 41L, 7L, 0);
        final PriceAlertJob second = new PriceAlertJob(2L, now, 42L, 7L, 0);
        when(jobs.due(now)).thenReturn(List.of(first, second)).thenReturn(List.of(first)).thenReturn(List.of());
        when(products.execute(new GetProductDetailCommand(7L))).thenReturn(product());
        when(targets.execute(List.of(7L))).thenReturn(Set.of(3L));
        when(jobs.startingCoupons(now, Set.of(3L))).thenReturn(Set.of(3L));
        when(prices.compare(any(), any(), any(), any(), any(), any())).thenReturn(Optional.empty());

        service.dispatch();

        verify(targets, times(2)).execute(List.of(7L));
        verify(jobs, times(2)).startingCoupons(now, Set.of(3L));
        verify(products, times(3)).execute(new GetProductDetailCommand(7L));
        verify(notifications).finishPriceAlert(second, Optional.empty());
    }

    @Test
    void 실패_지표는_저장된_결과만_집계한다() {
        final PriceAlertJob retried = new PriceAlertJob(1L, now, 41L, 7L, 0);
        final PriceAlertJob failed = new PriceAlertJob(2L, now, 42L, 7L, 3);
        final PriceAlertJob taken = new PriceAlertJob(3L, now, 43L, 7L, 0);
        when(jobs.due(now)).thenReturn(List.of(retried, failed, taken)).thenReturn(List.of());
        when(products.execute(any())).thenThrow(new IllegalStateException("조회 실패"));
        when(jobs.fail(eq(retried), any())).thenReturn(Optional.of(PriceAlertFailure.RETRY));
        when(jobs.fail(eq(failed), any())).thenReturn(Optional.of(PriceAlertFailure.FAILED));
        when(jobs.fail(eq(taken), any())).thenReturn(Optional.empty());

        service.dispatch();

        assertThat(metrics.counter("price.alert.failure", "result", "retry").count()).isEqualTo(1);
        assertThat(metrics.counter("price.alert.failure", "result", "failed").count()).isEqualTo(1);
    }

    private GetProductDetailResult product() {
        return new GetProductDetailResult(7L, "도서", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설", null,
            new BigDecimal("20000"), new BigDecimal("18000"), 0L, BigDecimal.ZERO, 1, List.of());
    }
}
