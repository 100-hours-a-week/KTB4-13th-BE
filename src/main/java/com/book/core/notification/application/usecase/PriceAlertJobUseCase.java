package com.book.core.notification.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.notification.application.port.PriceAlertRepositoryPort;
import com.book.core.notification.application.result.CouponAlertScan;
import com.book.core.notification.application.result.PriceAlertFailure;
import com.book.core.notification.application.result.PriceAlertJob;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class PriceAlertJobUseCase {
    private static final int PAGE_SIZE = 100;
    private final PriceAlertRepositoryPort jobs;

    /** 작업 저장과 커서 이동은 함께 커밋한다. 한 상품의 마지막 페이지에서만 다음 상품으로 이동한다. */
    @Transactional
    public boolean discoverPage(final LocalDateTime now) {
        final Optional<CouponAlertScan> pending = jobs.lockNextScan(now);
        if (pending.isEmpty()) {
            return false;
        }
        final CouponAlertScan scan = pending.get();
        // 회원 커서가 남아 있으면 재고가 바뀌어도 처리 중이던 상품을 이어서 조회한다.
        final Optional<Long> product = scan.userCursor() > 0 ? Optional.of(scan.productCursor()) : jobs.nextProduct(scan);
        if (product.isEmpty()) {
            jobs.advance(scan, scan.productCursor(), 0, true);
            return true;
        }
        final long productId = product.get();
        final List<Long> users = jobs.interestedUsers(scan, productId, PAGE_SIZE);
        if (!users.isEmpty()) {
            jobs.enqueue(scan, productId, users);
        }
        if (users.size() == PAGE_SIZE) {
            jobs.advance(scan, productId, users.getLast(), false);
        } else {
            jobs.advance(scan, productId, 0, false);
        }
        return true;
    }

    @Transactional(readOnly = true)
    public List<PriceAlertJob> due(final LocalDateTime now) {
        return jobs.due(now, PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public Set<Long> startingCoupons(final LocalDateTime startsAt, final Set<Long> couponIds) {
        return jobs.startingCoupons(startsAt, couponIds);
    }

    /** 저장한 결과를 반환한다. 다른 실행이 먼저 처리한 작업이면 비어 있다. */
    @Transactional
    public Optional<PriceAlertFailure> fail(final PriceAlertJob job, final LocalDateTime now) {
        final LocalDateTime retryAt = switch (job.failures()) {
            case 0 -> now.plusSeconds(10);
            case 1 -> now.plusMinutes(1);
            case 2 -> now.plusMinutes(5);
            default -> null;
        };
        if (!jobs.fail(job, retryAt)) {
            return Optional.empty();
        }
        return Optional.of(retryAt == null ? PriceAlertFailure.FAILED : PriceAlertFailure.RETRY);
    }
}
