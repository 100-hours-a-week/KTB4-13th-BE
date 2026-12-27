package com.book.core.cart.application.port;

@FunctionalInterface
public interface CartProductStockValidator {
    void validateAvailableStock(final Long productId, final int quantity);
}
