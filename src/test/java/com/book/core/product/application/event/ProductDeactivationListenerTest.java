package com.book.core.product.application.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.book.application.event.BookDeactivated;
import com.book.core.product.application.port.ProductCacheInvalidator;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ProductDeactivationListenerTest {
    private final ProductCacheInvalidator cacheInvalidator = mock(ProductCacheInvalidator.class);
    private final ProductDetailRepositoryPort productRepository = mock(ProductDetailRepositoryPort.class);
    private final ProductDeactivationListener listener = new ProductDeactivationListener(cacheInvalidator, productRepository);

    @BeforeEach
    void startSynchronization() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void 커밋_전과_커밋_후에_상품_캐시를_지운다() {
        listener.onProductDeactivated(new ProductDeactivated(20L));
        verify(cacheInvalidator).invalidate(20L);

        afterCommit();

        verify(cacheInvalidator, times(2)).invalidate(20L);
    }

    @Test
    void 커밋_전_삭제에_실패하면_예외를_전파해_비활성화를_롤백한다() {
        doThrow(new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE)).when(cacheInvalidator).invalidate(20L);

        assertThatThrownBy(() -> listener.onProductDeactivated(new ProductDeactivated(20L))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE));
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    void 커밋_후_삭제에_실패해도_예외를_전파하지_않는다() {
        listener.onProductDeactivated(new ProductDeactivated(20L));
        doThrow(new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE)).when(cacheInvalidator).invalidate(20L);

        afterCommit();

        verify(cacheInvalidator, times(2)).invalidate(20L);
    }

    @Test
    void 도서를_비활성화하면_연결된_상품의_캐시를_지운다() {
        when(productRepository.findProductIdByBookId(30L)).thenReturn(Optional.of(20L));

        listener.onBookDeactivated(new BookDeactivated(30L));

        verify(cacheInvalidator).invalidate(20L);
    }

    @Test
    void 연결된_상품이_없으면_캐시를_지우지_않는다() {
        when(productRepository.findProductIdByBookId(31L)).thenReturn(Optional.empty());

        listener.onBookDeactivated(new BookDeactivated(31L));

        verifyNoInteractions(cacheInvalidator);
    }

    private static void afterCommit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }
}
