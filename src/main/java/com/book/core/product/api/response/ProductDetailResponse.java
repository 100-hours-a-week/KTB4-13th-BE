package com.book.core.product.api.response;

import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

public record ProductDetailResponse(Long productId, String itemName, String thumbnailUrl, String author, String publisher,
    String publishedAt, String category, String description, BigDecimal salePrice, BigDecimal discountedPrice, Long reviewCount,
    BigDecimal reviewRate,
    @Schema(description = "상품 또는 카테고리에 연결된 활성 쿠폰 ID 목록. 만료 쿠폰도 포함합니다.") List<Long> couponIds) {
    public static ProductDetailResponse from(final ProductDetailWithoutStock result) {
        final ProductDetail detail = result.detail();
        return new ProductDetailResponse(detail.productId(), detail.itemName(), detail.thumbnailUrl(), detail.author(),
            detail.publisher(), detail.publishedAt().toString(), detail.category(), detail.description(), detail.salePrice(),
            detail.discountedPrice(), 0L, BigDecimal.ZERO, result.couponIds());
    }
}
