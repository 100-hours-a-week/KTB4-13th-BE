package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import com.book.core.product.application.result.ProductDetail;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class GetProductDetailForDisplayUseCase {
    private final ProductDetailRepositoryPort productRepository;

    @Transactional(readOnly = true)
    public ProductDetail execute(final Long productId) {
        return productRepository.findActiveDetail(productId)
            .orElseThrow(() -> new CoreException(ErrorCode.PRODUCT_NOT_FOUND));
    }
}
