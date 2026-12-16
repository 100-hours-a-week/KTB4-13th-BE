package com.book.core.product.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.port.ProductRepositoryPort;
import com.book.core.product.domain.Product;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeactivateProductUseCaseTest {
    private final ProductRepositoryPort productRepository = mock(ProductRepositoryPort.class);
    private final DeactivateProductUseCase useCase = new DeactivateProductUseCase(productRepository);

    @Test
    void 활성_상품을_비활성화한다() {
        final Product product = mock(Product.class);
        when(product.isActive()).thenReturn(true);
        when(productRepository.findByIds(List.of(20L))).thenReturn(List.of(product));

        useCase.execute(new DeactivateProductCommand(20L));

        verify(product).delete();
    }

    @Test
    void 이미_비활성인_상품은_다시_바꾸지_않고_성공한다() {
        final Product product = mock(Product.class);
        when(product.isActive()).thenReturn(false);
        when(productRepository.findByIds(List.of(20L))).thenReturn(List.of(product));

        useCase.execute(new DeactivateProductCommand(20L));

        verify(product, never()).delete();
    }

    @Test
    void 상품이_없으면_404를_반환한다() {
        when(productRepository.findByIds(List.of(20L))).thenReturn(List.of());

        assertThatThrownBy(() -> useCase.execute(new DeactivateProductCommand(20L))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_NOT_FOUND));
    }
}
