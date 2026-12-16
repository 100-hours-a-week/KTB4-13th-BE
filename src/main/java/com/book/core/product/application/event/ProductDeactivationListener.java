package com.book.core.product.application.event;

import com.book.common.exception.CoreException;
import com.book.core.book.application.event.BookDeactivated;
import com.book.core.product.application.port.ProductCacheInvalidator;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
@RequiredArgsConstructor
@Slf4j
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
        // 커밋 전 삭제에 실패하면 비활성화를 롤백합니다.
        cacheInvalidator.invalidate(productId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // 커밋 전 삭제와 커밋 사이에 저장된 활성 상품 정보를 지웁니다.
                try {
                    cacheInvalidator.invalidate(productId);
                } catch (final CoreException exception) {
                    final String cause = exception.getClass().getSimpleName();
                    log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                        .log("[PRODUCT] 비활성화 커밋 후 상품 캐시 삭제에 실패했습니다. productId={}, cause={}", productId, cause);
                }
            }
        });
    }
}
