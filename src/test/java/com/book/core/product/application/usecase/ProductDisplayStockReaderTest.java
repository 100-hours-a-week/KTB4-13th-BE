package com.book.core.product.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductInventoryRepositoryPort;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ProductDisplayStockReaderTest {
    private final ProductInventoryRepositoryPort inventory = mock(ProductInventoryRepositoryPort.class);
    private final ProductDisplayStockReader useCase = new ProductDisplayStockReader(inventory);

    @Test
    void 활성_상품의_가용_수량을_읽는다() {
        when(inventory.findAvailableQuantityForActiveProduct(1L)).thenReturn(Optional.of(10));

        assertThat(useCase.execute(1L)).isEqualTo(10);
    }

    @Test
    void 비활성_상품은_404를_반환한다() {
        assertThatThrownBy(() -> useCase.execute(1L)).isInstanceOfSatisfying(CoreException.class,
            exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_NOT_FOUND));
    }
}
