package com.book.core.cancel.application.event;

import java.util.List;

public record OrderItemsFullyRefunded(Long userId, List<Long> orderItemIds) {
}
