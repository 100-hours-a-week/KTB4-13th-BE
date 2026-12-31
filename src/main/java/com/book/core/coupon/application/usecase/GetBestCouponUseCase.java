package com.book.core.coupon.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.coupon.application.port.CouponCacheRepositoryPort;
import com.book.core.coupon.application.port.CouponRepositoryPort;
import com.book.core.coupon.application.port.CouponStockPort.Availability;
import com.book.core.coupon.application.port.CouponStockPort;
import com.book.core.coupon.application.port.OwnedCouponRepositoryPort;
import com.book.core.coupon.application.result.BestCouponResult;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponPriceDrop;
import com.book.core.coupon.domain.Coupon;
import com.book.core.coupon.domain.CouponIssuePolicy;
import com.book.core.coupon.domain.OwnedCoupon;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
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
    private static final Comparator<CouponPriceCandidate> PREFERENCE = Comparator.comparing(CouponPriceCandidate::discountAmount).reversed()
        .thenComparing(CouponPriceCandidate::owned, Comparator.reverseOrder())
        .thenComparing((final CouponPriceCandidate candidate) -> candidate.coupon().expiredAt())
        .thenComparing((final CouponPriceCandidate candidate) -> candidate.coupon().id());

    private final CouponRepositoryPort couponRepository;
    private final OwnedCouponRepositoryPort ownedCouponRepository;
    private final CouponCacheRepositoryPort couponCacheRepository;
    private final CouponStockPort couponStockPort;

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
        final Set<Long> owned = usableIds(userId, couponIds, now);
        return best(eligible(userId, couponIds, now, owned), owned, couponIds, salePrice).map(CouponPriceCandidate::toResult);
    }

    /** 두 가격에 동일한 보유·발급 가능 상태를 적용한다. */
    @Transactional(readOnly = true)
    public Optional<CouponPriceDrop> compare(
        final Long userId,
        final BigDecimal previousPrice,
        final Set<Long> previousIds,
        final BigDecimal currentPrice,
        final Set<Long> currentIds,
        final LocalDateTime now
    ) {
        final Set<Long> ids = new HashSet<>(previousIds);
        ids.addAll(currentIds);
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        final Set<Long> owned = new HashSet<>(usableIds(userId, ids, now));
        final Set<Long> issued = ownedCouponRepository.findIssuedCouponIds(userId, ids);
        final List<Coupon> candidates = new ArrayList<>();
        for (final Coupon coupon : couponRepository.findActiveByIds(ids)) {
            if (!owned.contains(coupon.id())) {
                final Availability availability = issued.contains(coupon.id()) ? Availability.SOLD_OUT
                    : liveAvailability(userId, coupon, now);
                if (availability == Availability.SOLD_OUT) {
                    continue;
                }
                if (availability == Availability.RESERVED) {
                    owned.add(coupon.id());
                }
            }
            candidates.add(coupon);
        }
        final BigDecimal before = previousPrice.subtract(best(candidates, owned, previousIds, previousPrice)
            .map(CouponPriceCandidate::discountAmount).orElse(BigDecimal.ZERO));
        return best(candidates, owned, currentIds, currentPrice)
            .filter((final CouponPriceCandidate winner) -> currentPrice.subtract(winner.discountAmount()).compareTo(before) < 0)
            .map((final CouponPriceCandidate winner) -> new CouponPriceDrop(before, currentPrice.subtract(winner.discountAmount()),
                winner.toResult(), winner.coupon().expiredAt()));
    }

    /** 접수했지만 아직 DB에 저장되지 않은 쿠폰만 RESERVED로 본다. Redis를 읽지 못하면 호출자가 재시도하도록 예외를 전파한다. */
    private Availability liveAvailability(final Long userId, final Coupon coupon, final LocalDateTime now) {
        if (!coupon.isIssuableAt(now)) {
            return Availability.SOLD_OUT;
        }
        final Availability availability = couponStockPort.availability(coupon.id(), userId);
        if (availability == Availability.AVAILABLE && coupon.isSoldOut()) {
            return Availability.SOLD_OUT;
        }
        return availability;
    }

    private Set<Long> usableIds(final Long userId, final Collection<Long> ids, final LocalDateTime now) {
        if (userId == null) {
            return Set.of();
        }
        return couponIdsOf(ownedCouponRepository.findUsableByCouponIds(userId, ids, now));
    }

    private List<Coupon> eligible(
        final Long userId,
        final Collection<Long> ids,
        final LocalDateTime now,
        final Set<Long> owned
    ) {
        return couponRepository.findActiveByIds(ids).stream()
            .filter((final Coupon coupon) -> owned.contains(coupon.id()) || isReceivable(userId, coupon, now)).toList();
    }

    private Optional<CouponPriceCandidate> best(
        final List<Coupon> candidates,
        final Set<Long> owned,
        final Collection<Long> ids,
        final BigDecimal salePrice
    ) {
        return candidates.stream().filter((final Coupon coupon) -> ids.contains(coupon.id()))
            .filter((final Coupon coupon) -> salePrice.compareTo(coupon.minOrderAmount()) >= 0)
            .map((final Coupon coupon) -> new CouponPriceCandidate(coupon, coupon.discountAmount(salePrice), owned.contains(coupon.id())))
            .min(PREFERENCE);
    }

    private boolean isReceivable(final Long userId, final Coupon coupon, final LocalDateTime now) {
        final CouponIssueState state = issueState(coupon);
        final CouponIssuePolicy policy = state.policy();
        if (!policy.isIssuableAt(now) || state.stock() == Stock.EXHAUSTED) {
            return false;
        }
        if (policy.soldOut() && (state.stock() != Stock.AVAILABLE || !coupon.isIssuableAt(now) || coupon.isSoldOut())) {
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

}
