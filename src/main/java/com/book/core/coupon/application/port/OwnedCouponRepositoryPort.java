package com.book.core.coupon.application.port;

import com.book.core.coupon.domain.OwnedCoupon;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface OwnedCouponRepositoryPort {
    Optional<OwnedCoupon> findByUserIdAndCouponId(final Long userId, final Long couponId);

    boolean existsByUserIdAndCouponId(final Long userId, final Long couponId);

    /** 삭제된 보유 기록까지 포함해 이미 발급받은 쿠폰 ID를 찾는다. */
    Set<Long> findIssuedCouponIds(final Long userId, final Collection<Long> couponIds);

    List<OwnedCoupon> findActiveByUserId(final Long userId);

    Optional<OwnedCoupon> findById(final Long ownedCouponId);

    List<OwnedCoupon> findUsableByCouponIds(final Long userId, final Collection<Long> couponIds, final LocalDateTime expiredAtAfter);

    List<OwnedCoupon> findUsable(final Long userId, final LocalDateTime now);

    OwnedCoupon save(final OwnedCoupon ownedCoupon);
}
