package com.book.core.product.application.service;

import com.book.core.book.application.command.DeactivateBookCommand;
import com.book.core.book.application.usecase.DeactivateBookUseCase;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.usecase.DeactivateProductUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProductAdminService {
    private final DeactivateProductUseCase deactivateProductUseCase;
    private final DeactivateBookUseCase deactivateBookUseCase;

    public void deactivateProduct(final DeactivateProductCommand command) {
        deactivateProductUseCase.execute(command);
    }

    public void deactivateBook(final DeactivateBookCommand command) {
        deactivateBookUseCase.execute(command);
    }
}
