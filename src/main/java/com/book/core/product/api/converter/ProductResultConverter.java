package com.book.core.product.api.converter;

import com.book.core.product.api.response.ProductCouponPriceResponse;
import com.book.core.product.api.response.ProductDetailResponse;
import com.book.core.product.api.response.ProductListResponse;
import com.book.core.product.application.result.GetProductsResult;
import com.book.core.product.application.result.ProductCouponPriceResult;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import org.springframework.stereotype.Component;

@Component
public class ProductResultConverter {
    public ProductDetailResponse toGetProductDetailResponse(final ProductDetailWithoutStock result) {
        return ProductDetailResponse.from(result);
    }

    public ProductListResponse toGetProductsResponse(final GetProductsResult result) {
        return ProductListResponse.from(result);
    }

    public ProductCouponPriceResponse toCouponPriceResponse(final ProductCouponPriceResult result) {
        return ProductCouponPriceResponse.from(result);
    }
}
