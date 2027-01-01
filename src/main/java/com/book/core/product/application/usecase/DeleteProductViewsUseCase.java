package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.product.application.port.ProductViewRepositoryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class DeleteProductViewsUseCase {
    private final ProductViewRepositoryPort views;

    @Transactional
    public void execute(final Long userId) {
        views.deleteByUserId(userId);
    }
}
