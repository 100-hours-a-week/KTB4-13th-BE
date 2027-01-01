package com.book.core.notification.application.port;

import com.book.core.notification.application.result.CouponAlertScan;
import com.book.core.notification.application.result.PriceAlertJob;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface PriceAlertRepositoryPort {
    Optional<CouponAlertScan> lockNextScan(LocalDateTime now);

    Optional<Long> nextProduct(CouponAlertScan scan);

    List<Long> interestedUsers(CouponAlertScan scan, long productId, int limit);

    void enqueue(CouponAlertScan scan, long productId, List<Long> users);

    void advance(CouponAlertScan scan, long productId, long userId, boolean completed);

    List<PriceAlertJob> due(LocalDateTime now, int limit);

    boolean complete(PriceAlertJob job, String state);

    boolean fail(PriceAlertJob job, LocalDateTime retryAt);

    Set<Long> startingCoupons(LocalDateTime startsAt, Set<Long> couponIds);
}
