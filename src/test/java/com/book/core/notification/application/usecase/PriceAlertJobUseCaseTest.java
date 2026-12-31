package com.book.core.notification.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.notification.application.port.PriceAlertRepositoryPort;
import com.book.core.notification.application.result.CouponAlertScan;
import com.book.core.notification.application.result.PriceAlertFailure;
import com.book.core.notification.application.result.PriceAlertJob;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class PriceAlertJobUseCaseTest {
    private final PriceAlertRepositoryPort jobs = mock(PriceAlertRepositoryPort.class);
    private final PriceAlertJobUseCase useCase = new PriceAlertJobUseCase(jobs);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 30, 10, 0);

    @Test
    void 다음_페이지에_활성_관심_회원이_없으면_알림을_등록하지_않는다() {
        final CouponAlertScan scan = new CouponAlertScan(3L, now, 0L, 0L);
        when(jobs.lockNextScan(now)).thenReturn(Optional.of(scan));
        when(jobs.nextProduct(scan)).thenReturn(Optional.of(7L));
        assertThat(useCase.discoverPage(now)).isTrue();
        verify(jobs).advance(scan, 7L, 0L, false);
        org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).enqueue(scan, 7L, List.of());
    }

    @Test
    void 재개한_작업은_대기_시각과_쿠폰_시작_시각을_각각_사용한다() {
        final PriceAlertJob job = new PriceAlertJob(8L, now.minusDays(1), 42L, 7L, 1);
        when(jobs.due(now, 100)).thenReturn(List.of(job));
        when(jobs.startingCoupons(job.startsAt(), Set.of(2L, 3L))).thenReturn(Set.of(3L));
        assertThat(useCase.due(now)).containsExactly(job);
        assertThat(useCase.startingCoupons(job.startsAt(), Set.of(2L, 3L))).containsExactly(3L);
    }

    @Test
    void 마지막_페이지가_끝날_때까지_같은_상품에서_회원_커서만_옮긴다() {
        final CouponAlertScan first = new CouponAlertScan(3L, now, 5L, 0L);
        final CouponAlertScan resumed = new CouponAlertScan(3L, now, 7L, 100L);
        final CouponAlertScan last = new CouponAlertScan(3L, now, 7L, 0L);
        final List<Long> users = LongStream.rangeClosed(1, 100).boxed().toList();
        when(jobs.lockNextScan(now)).thenReturn(Optional.of(first)).thenReturn(Optional.of(resumed))
            .thenReturn(Optional.of(last)).thenReturn(Optional.empty());
        when(jobs.nextProduct(first)).thenReturn(Optional.of(7L));
        when(jobs.interestedUsers(first, 7L, 100)).thenReturn(users);
        when(jobs.interestedUsers(resumed, 7L, 100)).thenReturn(List.of(101L));

        assertThat(useCase.discoverPage(now)).isTrue();
        verify(jobs).advance(first, 7L, 100L, false);
        assertThat(useCase.discoverPage(now)).isTrue();
        verify(jobs).enqueue(resumed, 7L, List.of(101L));
        verify(jobs).advance(resumed, 7L, 0L, false);
        assertThat(useCase.discoverPage(now)).isTrue();
        verify(jobs).advance(last, 7L, 0L, true);
        assertThat(useCase.discoverPage(now)).isFalse();
    }

    @Test
    void 최초_실패와_재시도_세_번을_구분한다() {
        for (final int attempt : List.of(0, 1, 2, 3)) {
            final PriceAlertJob job = new PriceAlertJob(1L, now, 2L, 3L, attempt);
            when(jobs.fail(eq(job), any())).thenReturn(true);
            assertThat(useCase.fail(job, now)).contains(attempt == 3 ? PriceAlertFailure.FAILED : PriceAlertFailure.RETRY);
            if (attempt == 3) {
                verify(jobs).fail(job, null);
            } else {
                verify(jobs).fail(job, now.plusSeconds(List.of(10, 60, 300).get(attempt)));
            }
        }
    }
}
