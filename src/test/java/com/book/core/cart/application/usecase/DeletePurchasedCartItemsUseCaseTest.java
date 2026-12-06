package com.book.core.cart.application.usecase;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

class DeletePurchasedCartItemsUseCaseTest {
    private final DeleteCartItemsByProductsUseCase deleteByProducts = mock(DeleteCartItemsByProductsUseCase.class);
    private final DeletePurchasedCartItemsUseCase deletePurchased = new DeletePurchasedCartItemsUseCase(deleteByProducts);

    @Test
    void 장바구니_버전_충돌이면_다시_시도해_구매_상품을_뺀다() {
        doThrow(new ObjectOptimisticLockingFailureException("Cart", 1L)).doNothing().when(deleteByProducts)
            .execute(42L, List.of(100L));
        deletePurchased.execute(42L, List.of(100L));
        verify(deleteByProducts, times(2)).execute(42L, List.of(100L));
    }

    @Test
    void 세_번_모두_충돌하면_충돌을_호출자에게_전파한다() {
        doThrow(new ObjectOptimisticLockingFailureException("Cart", 1L)).when(deleteByProducts).execute(42L, List.of(100L));
        assertThatThrownBy(() -> deletePurchased.execute(42L, List.of(100L)))
            .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        verify(deleteByProducts, times(3)).execute(42L, List.of(100L));
    }

    @Test
    void 버전_충돌이_아닌_오류는_다시_시도하지_않는다() {
        doThrow(new IllegalStateException("db down")).when(deleteByProducts).execute(42L, List.of(100L));
        assertThatThrownBy(() -> deletePurchased.execute(42L, List.of(100L))).isInstanceOf(IllegalStateException.class);
        verify(deleteByProducts).execute(42L, List.of(100L));
    }
}
