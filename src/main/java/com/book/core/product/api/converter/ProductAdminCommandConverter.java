package com.book.core.product.api.converter;

import com.book.core.book.application.command.DeactivateBookCommand;
import com.book.core.product.application.command.DeactivateProductCommand;
import org.springframework.stereotype.Component;

@Component
public class ProductAdminCommandConverter {
    public DeactivateProductCommand toDeactivateProductCommand(final Long productId) {
        return new DeactivateProductCommand(productId);
    }

    public DeactivateBookCommand toDeactivateBookCommand(final Long bookId) {
        return new DeactivateBookCommand(bookId);
    }
}
