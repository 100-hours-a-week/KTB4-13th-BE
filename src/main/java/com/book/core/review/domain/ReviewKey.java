package com.book.core.review.domain;

public record ReviewKey(Long userId, String key) {
    public static String forOrderItem(final Long orderItemId) {
        return "ORDER_ITEM_" + orderItemId;
    }
}
