package com.book.core.product.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductInventoryRepositoryPort;
import com.book.core.product.application.port.ProductStockCache;
import java.util.Optional;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class GetProductDisplayStockUseCaseTest {
    private final ProductInventoryRepositoryPort inventory = mock(ProductInventoryRepositoryPort.class);
    private final ProductStockCache cache = mock(ProductStockCache.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final SimpleTransactionStatus transactionStatus = new SimpleTransactionStatus();
    private final GetProductDisplayStockUseCase useCase = new GetProductDisplayStockUseCase(inventory, cache, transactionManager);

    @Test
    void 캐시에_수량이_있으면_DB_조회를_생략한다() {
        when(cache.getStock(eq(1L), any())).thenReturn(10);

        assertThat(useCase.execute(1L)).isEqualTo(10);

        verifyNoInteractions(inventory, transactionManager);
    }

    @Test
    void 캐시가_로딩을_요청하면_활성_상품의_가용_수량을_읽는다() {
        runStockLoader();
        when(inventory.findAvailableQuantityForActiveProduct(1L)).thenReturn(Optional.of(10));

        assertThat(useCase.execute(1L)).isEqualTo(10);

        final InOrder lookupOrder = inOrder(transactionManager, inventory);
        lookupOrder.verify(transactionManager).getTransaction(argThat(TransactionDefinition::isReadOnly));
        lookupOrder.verify(inventory).findAvailableQuantityForActiveProduct(1L);
        lookupOrder.verify(transactionManager).commit(transactionStatus);
    }

    @Test
    void 비활성_상품은_404를_반환한다() {
        runStockLoader();
        when(inventory.findAvailableQuantityForActiveProduct(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> useCase.execute(1L)).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_NOT_FOUND));
    }

    private void runStockLoader() {
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(cache.getStock(eq(1L), any()))
            .thenAnswer((final InvocationOnMock invocation) -> invocation.<IntSupplier>getArgument(1).getAsInt());
    }
}
