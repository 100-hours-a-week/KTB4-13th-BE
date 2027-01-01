package com.book.core.coupon.application.port;

import java.util.Set;

public interface CouponStockPort {
    enum Availability {
        AVAILABLE,
        SOLD_OUT,
        RESERVED
    }

    /** 발급 접수와 같은 기준으로 회원이 지금 쿠폰을 받을 수 있는지 읽는다. */
    Availability availability(long couponId, long userId);

    void initialize(final Long couponId, final int quantity);

    boolean hasSoldOutSignal(final Long couponId);

    CouponStockSnapshot readSnapshot(final long couponId);

    boolean repairSnapshot(long couponId, CouponStockSnapshot observed, Set<Long> missingUserIds);
}
