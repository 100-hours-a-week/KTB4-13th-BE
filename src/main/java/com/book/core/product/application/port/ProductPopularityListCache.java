package com.book.core.product.application.port;

import com.book.core.product.application.result.GetProductsResult;
import java.util.function.Supplier;

public interface ProductPopularityListCache {
    GetProductsResult getFirstPage(Long categoryId, int pageSize, Supplier<GetProductsResult> loader);
}
