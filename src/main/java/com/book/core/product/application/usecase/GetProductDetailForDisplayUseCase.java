package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.ProductDetail;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@UseCase
@RequiredArgsConstructor
public class GetProductDetailForDisplayUseCase {
    private final ProductDetailRepositoryPort productRepository;
    private final ProductDetailCache cache;
    private final PlatformTransactionManager transactionManager;

    public ProductDetail execute(final Long productId) {
        return cache.getDetail(productId, () -> loadProductDetail(productId))
            .orElseThrow(() -> new CoreException(ErrorCode.PRODUCT_NOT_FOUND));
    }

    private Optional<ProductDetail> loadProductDetail(final Long productId) {
        final TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        return transaction.execute((final TransactionStatus status) -> productRepository.findActiveDetail(productId));
    }
}
