package com.book.core.coupon.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.coupon.application.port.CouponCacheRepositoryPort;
import com.book.core.coupon.application.port.CouponRepositoryPort;
import com.book.core.coupon.application.port.OwnedCouponRepositoryPort;
import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.domain.Coupon;
import com.book.core.coupon.domain.CouponIssuePolicy;
import com.book.core.coupon.domain.OwnedCoupon;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

/** 상품 1개를 살 때 보유 쿠폰이나 받을 수 있는 쿠폰 중 할인액이 가장 큰 쿠폰 1장을 고른다. */
@Slf4j
@UseCase
@RequiredArgsConstructor
public class GetBestCouponUseCase {
    private static final Comparator<Candidate> PREFERENCE = Comparator.comparing(Candidate::discountAmount).reversed()
        .thenComparing(Candidate::owned, Comparator.reverseOrder())
        .thenComparing((final Candidate candidate) -> candidate.coupon().expiredAt())
        .thenComparing((final Candidate candidate) -> candidate.coupon().id());

    private final CouponRepositoryPort couponRepository;
    private final OwnedCouponRepositoryPort ownedCouponRepository;
    private final CouponCacheRepositoryPort couponCacheRepository;

    @Transactional(readOnly = true)
    public Optional<BestCouponResult> execute(
        final Long userId,
        final Collection<Long> couponIds,
        final BigDecimal salePrice,
        final LocalDateTime now
    ) {
        if (couponIds.isEmpty()) {
            return Optional.empty();
        }
        final Set<Long> usableCouponIds = userId == null ? Set.of()
            : couponIdsOf(ownedCouponRepository.findOwnedCouponIds(userId, couponIds, now));
        return couponRepository.findActiveByIds(couponIds).stream()
            .filter((final Coupon coupon) -> usableCouponIds.contains(coupon.id()) || isReceivable(userId, coupon, now))
            .filter((final Coupon coupon) -> salePrice.compareTo(coupon.minOrderAmount()) >= 0)
            .filter((final Coupon coupon) -> coupon.discountAmount(salePrice).compareTo(salePrice) <= 0)
            .map((final Coupon coupon) -> new Candidate(coupon, coupon.discountAmount(salePrice), usableCouponIds.contains(coupon.id())))
            .min(PREFERENCE).map(Candidate::toResult);
    }

    private boolean isReceivable(final Long userId, final Coupon coupon, final LocalDateTime now) {
        final CouponIssueState state = issueState(coupon);
        final CouponIssuePolicy policy = state.policy();
        if (!policy.isIssuableAt(now) || policy.soldOut() || state.stock() == Stock.EXHAUSTED) {
            return false;
        }
        // 발급 API와 같은 기준으로, 삭제된 보유 기록까지 이미 받은 쿠폰으로 본다.
        return userId == null || !ownedCouponRepository.existsByUserIdAndCouponId(userId, coupon.id());
    }

    private CouponIssueState issueState(final Coupon coupon) {
        try {
            return couponCacheRepository.getOrLoad(coupon.id(), () -> CouponIssuePolicy.from(coupon));
        } catch (final RuntimeException exception) {
            log.warn("[COUPON] 쿠폰 적용가 계산 중 발급 정책 캐시를 읽지 못해 DB 정책으로 판단합니다. couponId={}, cause={}", coupon.id(),
                exception.getMessage());
            return new CouponIssueState(CouponIssuePolicy.from(coupon), Stock.UNKNOWN);
        }
    }

    private static Set<Long> couponIdsOf(final Collection<OwnedCoupon> ownedCoupons) {
        return ownedCoupons.stream().map(OwnedCoupon::couponId).collect(Collectors.toSet());
    }

    private record Candidate(Coupon coupon, BigDecimal discountAmount, boolean owned) {
        BestCouponResult toResult() {
            return new BestCouponResult(coupon.id(), coupon.name(), discountAmount, owned);
        }
    }
}
