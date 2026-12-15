package com.book.core.product.api.response;

import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import java.math.BigDecimal;
import java.util.List;

public record ProductDetailWithoutStockResponse(Long productId, String itemName, String thumbnailUrl, String author, String publisher,
    String publishedAt, String category, String description, BigDecimal salePrice, BigDecimal discountedPrice, Long reviewCount,
    BigDecimal reviewRate, List<Long> couponIds) {
    public static ProductDetailWithoutStockResponse from(final ProductDetailWithoutStock result) {
        final ProductDetail detail = result.detail();
        return new ProductDetailWithoutStockResponse(detail.productId(), detail.itemName(), detail.thumbnailUrl(), detail.author(),
            detail.publisher(), detail.publishedAt().toString(), detail.category(), detail.description(), detail.salePrice(),
            detail.discountedPrice(), 0L, BigDecimal.ZERO, result.couponIds());
    }
}
