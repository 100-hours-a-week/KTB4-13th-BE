package com.book.core.product.application.event;

import com.book.core.book.application.event.BookDeactivated;
import com.book.core.product.application.port.ProductCacheInvalidator;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
@RequiredArgsConstructor
class ProductDeactivationListener {
    private final ProductCacheInvalidator cacheInvalidator;
    private final ProductDetailRepositoryPort productRepository;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onProductDeactivated(final ProductDeactivated event) {
        invalidate(event.productId());
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onBookDeactivated(final BookDeactivated event) {
        productRepository.findProductIdByBookId(event.bookId()).ifPresent(this::invalidate);
    }

    private void invalidate(final Long productId) {
        final String token = UUID.randomUUID().toString();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(final int status) {
                if (status != STATUS_UNKNOWN) {
                    cacheInvalidator.finishInvalidation(productId, token);
                }
            }
        });
        cacheInvalidator.beginInvalidation(productId, token);
    }
}
