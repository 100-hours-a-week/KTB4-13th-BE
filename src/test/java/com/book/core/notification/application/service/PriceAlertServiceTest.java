package com.book.core.notification.application.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.coupon.application.usecase.GetBestCouponUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.notification.application.usecase.CreateNotificationUseCase;
import com.book.core.notification.application.usecase.PriceAlertJobUseCase;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
}
