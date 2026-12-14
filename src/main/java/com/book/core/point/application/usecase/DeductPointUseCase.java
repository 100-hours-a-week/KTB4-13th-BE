package com.book.core.point.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.point.application.port.PointBalanceRepositoryPort;
import com.book.core.point.application.port.PointHistoryRepositoryPort;
import com.book.core.point.application.port.PointRecoveryRepositoryPort;
import com.book.core.point.domain.PointBalance;
import com.book.core.point.domain.PointHistory;
import com.book.core.point.domain.PointRecovery;
import com.book.core.point.domain.enums.PointType;
import java.math.BigDecimal;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
@Slf4j
public class DeductPointUseCase {
    private final PointBalanceRepositoryPort pointBalanceRepository;
    private final PointHistoryRepositoryPort pointHistoryRepository;
    private final PointRecoveryRepositoryPort recoveries;

    @Transactional
    public void execute(final Long userId, final PointType type, final Long referenceId, final BigDecimal amount) {
        deduct(userId, type, referenceId, amount, false);
    }

    @Transactional
    public void reclaim(final Long userId, final PointType type, final Long referenceId, final BigDecimal amount) {
        deduct(userId, type, referenceId, amount, true);
    }

    private void deduct(
        final Long userId,
        final PointType type,
        final Long referenceId,
        final BigDecimal amount,
        final boolean reclaim
    ) {
        if (amount.compareTo(BigDecimal.ZERO) == 0) {
            log.atDebug().addKeyValue("referenceId", referenceId).log("[POINT] 금액이 0이어서 포인트 차감을 생략합니다. type={}, referenceId={}", type,
                referenceId);
            return;
        }
        log.atDebug().addKeyValue("referenceId", referenceId).log("[POINT] 포인트 차감 처리를 시작합니다. type={}, referenceId={}", type, referenceId);

        final PointBalance balance =
            pointBalanceRepository.findByUserIdForUpdate(userId).orElseThrow(() -> new CoreException(ErrorCode.NOT_FOUND_DATA));
        if (reclaim && type == PointType.REVIEW) {
            reclaimReviewPoint(balance, referenceId, amount);
            return;
        }
        final BigDecimal deductedAmount = amount.negate();
        if (reclaim) {
            balance.reclaim(amount);
        } else {
            balance.apply(deductedAmount);
        }
        pointHistoryRepository.save(PointHistory.builder().userId(userId).type(type).referenceId(referenceId).amount(deductedAmount)
            .balanceAfter(balance.balance()).build());
        log.atInfo().addKeyValue("referenceId", referenceId).log("[POINT] 포인트 차감 처리를 마쳤습니다. type={}, referenceId={}", type, referenceId);
    }

    private void reclaimReviewPoint(final PointBalance balance, final Long reviewId, final BigDecimal amount) {
        if (reviewId == null || amount.signum() < 0) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        final Optional<PointRecovery> existing = recoveries.findBySource(PointType.REVIEW, reviewId);
        if (existing.isPresent()) {
            if (!existing.get().userId().equals(balance.userId()) || existing.get().originalAmount().compareTo(amount) != 0) {
                throw new CoreException(ErrorCode.INVALID_REQUEST);
            }
            return;
        }
        final BigDecimal collected = amount.min(balance.available());
        final BigDecimal remaining = amount.subtract(collected);
        recoveries.save(new PointRecovery(balance.userId(), PointType.REVIEW, reviewId, amount, remaining));
        if (collected.signum() > 0) {
            balance.apply(collected.negate());
            pointHistoryRepository.save(PointHistory.builder().userId(balance.userId()).type(PointType.REVIEW).referenceId(reviewId)
                .amount(collected.negate()).balanceAfter(balance.balance()).build());
        }
        log.atInfo().addKeyValue("referenceId", reviewId).log("[POINT] 리뷰 포인트 회수를 마쳤습니다. referenceId={}, collected={}, remaining={}",
            reviewId, collected, remaining);
    }
}
