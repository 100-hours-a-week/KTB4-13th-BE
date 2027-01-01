package com.book.core.coupon.infrastructure.persistence.repository;

import com.book.core.coupon.application.port.OwnedCouponRepositoryPort;
import com.book.core.coupon.domain.OwnedCoupon;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class OwnedCouponRepositoryAdapter implements OwnedCouponRepositoryPort {
    private final OwnedCouponJpaRepository ownedCouponRepository;
    private final OwnedCouponQueryRepository queryRepository;

    @Override
    public Optional<OwnedCoupon> findByUserIdAndCouponId(final Long userId, final Long couponId) {
        return ownedCouponRepository.findByUserIdAndCouponId(userId, couponId);
    }

    @Override
    public boolean existsByUserIdAndCouponId(final Long userId, final Long couponId) {
        return queryRepository.existsByUserIdAndCouponId(userId, couponId);
    }

    @Override
    public Set<Long> findIssuedCouponIds(final Long userId, final Collection<Long> couponIds) {
        return queryRepository.findIssuedCouponIds(userId, couponIds);
    }

    @Override
    public List<OwnedCoupon> findActiveByUserId(final Long userId) {
        return ownedCouponRepository.findByUserIdAndDeletedAtIsNull(userId);
    }

    @Override
    public Optional<OwnedCoupon> findById(final Long ownedCouponId) {
        return ownedCouponRepository.findById(ownedCouponId);
    }

    @Override
    public List<OwnedCoupon> findUsableByCouponIds(
        final Long userId,
        final Collection<Long> couponIds,
        final LocalDateTime expiredAtAfter
    ) {
        return queryRepository.findUsable(userId, couponIds, expiredAtAfter);
    }

    @Override
    public List<OwnedCoupon> findUsable(final Long userId, final LocalDateTime now) {
        return queryRepository.findUsable(userId, now);
    }

    @Override
    public OwnedCoupon save(final OwnedCoupon ownedCoupon) {
        return ownedCouponRepository.save(ownedCoupon);
    }
}
