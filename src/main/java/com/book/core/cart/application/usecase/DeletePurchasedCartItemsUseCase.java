package com.book.core.cart.application.usecase;

import com.book.common.annotation.UseCase;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;

/** 결제 후 구매 상품을 장바구니에서 빼고, 동시 장바구니 쓰기와 버전이 충돌하면 새 트랜잭션으로 다시 시도합니다. */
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
