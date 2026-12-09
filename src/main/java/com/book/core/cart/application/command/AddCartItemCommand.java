package com.book.core.cart.application.command;

/** requestKey가 null이면 중복 요청을 확인하지 않습니다. */
public record AddCartItemCommand(Long userId, Long productId, Integer quantity, String requestKey) {
    public AddCartItemCommand(final Long userId, final Long productId, final Integer quantity) {
        this(userId, productId, quantity, null);
    }
}
