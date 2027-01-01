package com.book.core.notification.application.result;

import java.time.LocalDateTime;

public record CouponAlertScan(long couponId, LocalDateTime startsAt, long productCursor, long userCursor) {
}
