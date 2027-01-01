package com.book.core.notification.application.result;

import java.time.LocalDateTime;

public record PriceAlertJob(long id, LocalDateTime startsAt, long userId, long productId, int failures) {
}
