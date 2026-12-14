package com.book.core.product.application.result;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProductDetail(Long productId, String itemName, String thumbnailUrl, String author, String publisher,
    LocalDate publishedAt, String category, String description, BigDecimal salePrice, BigDecimal discountedPrice) {
}
