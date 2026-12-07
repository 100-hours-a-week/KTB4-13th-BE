package com.book.core.product.application.service;

import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.usecase.GetProductDetailStockUseCase;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProductDetailReader {
    private final GetProductDetailUseCase getProductDetailUseCase;
    private final GetProductDetailStockUseCase getProductDetailStockUseCase;
    private final ProductDetailCache productDetailCache;

    public GetProductDetailResult getProductDetail(final GetProductDetailCommand command) {
        return productDetailCache.find(command.productId())
            .map(detail -> GetProductDetailResult.from(detail, getProductDetailStockUseCase.execute(command.productId())))
            .orElseGet(() -> loadProductDetail(command));
    }

    private GetProductDetailResult loadProductDetail(final GetProductDetailCommand command) {
        final var product = getProductDetailUseCase.execute(command);
        productDetailCache.store(product.detail());
        return product;
    }
}
