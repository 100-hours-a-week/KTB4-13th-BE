package com.book.core.product.application.result;

import java.util.List;

public record ProductDetailWithoutStock(ProductDetail detail, List<Long> couponIds) {
}
