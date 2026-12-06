package com.book.core.cart.application.usecase;

import com.book.common.annotation.UseCase;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;

@UseCase
@RequiredArgsConstructor
public class DeletePurchasedCartItemsUseCase {
    private static final int MAX_ATTEMPTS = 3;

    private final DeleteCartItemsByProductsUseCase deleteCartItemsByProductsUseCase;

    public void execute(final Long userId, final Collection<Long> productIds) {
        for (int attempt = 1;; attempt++) {
            try {
                deleteCartItemsByProductsUseCase.execute(userId, productIds);
                return;
            } catch (final OptimisticLockingFailureException conflict) {
                if (attempt == MAX_ATTEMPTS) {
                    throw conflict;
                }
            }
        }
    }
}
