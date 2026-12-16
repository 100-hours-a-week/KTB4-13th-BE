package com.book.core.product.api;

import com.book.common.config.security.UserId;
import com.book.common.response.ApiResponse;
import com.book.core.product.api.converter.ProductCommandConverter;
import com.book.core.product.api.converter.ProductResultConverter;
import com.book.core.product.api.response.ProductCouponPriceResponse;
import com.book.core.product.api.response.ProductDetailResponse;
import com.book.core.product.api.response.ProductDetailWithoutStockResponse;
import com.book.core.product.api.response.ProductListResponse;
import com.book.core.product.api.response.ProductStockResponse;
import com.book.core.product.api.spec.ProductControllerSpec;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.command.GetProductCouponPriceCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.result.ProductCouponPriceResult;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import com.book.core.product.application.service.ProductService;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequiredArgsConstructor
class ProductController implements ProductControllerSpec {
    private final ProductService productService;
    private final ProductCommandConverter commandConverter;
    private final ProductResultConverter resultConverter;

    @Override
    @GetMapping("/api/v1/products/{productId}")
    public ResponseEntity<ApiResponse<ProductDetailResponse>> getProductDetail(@Positive @PathVariable("productId") final Long productId) {
        final var command = commandConverter.toGetProductDetailCommand(productId);
        final var result = productService.getProductDetail(command);
        final var response = resultConverter.toGetProductDetailResponse(result);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @Override
    @GetMapping("/api/v2/products/{productId}")
    public ResponseEntity<ApiResponse<ProductDetailWithoutStockResponse>> getProductDetailWithoutStock(
        @Positive @PathVariable("productId") final Long productId
    ) {
        final GetProductDetailCommand command = commandConverter.toGetProductDetailCommand(productId);
        final ProductDetailWithoutStock result = productService.getProductDetailWithoutStock(command);
        return ResponseEntity.ok(ApiResponse.ok(resultConverter.toProductDetailWithoutStockResponse(result)));
    }

    @Override
    @GetMapping("/api/v1/products/{productId}/stock")
    public ResponseEntity<ApiResponse<ProductStockResponse>> getProductStock(
        @Positive @PathVariable("productId") final Long productId
    ) {
        final GetProductDetailCommand command = commandConverter.toGetProductDetailCommand(productId);
        final ProductStockResponse response = new ProductStockResponse(productId, productService.getProductStock(command));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(response));
    }

    @Override
    @DeleteMapping("/admin-api/v1/products/{productId}")
    public ResponseEntity<Void> deactivateProduct(@Positive @PathVariable("productId") final Long productId) {
        final DeactivateProductCommand command = commandConverter.toDeactivateProductCommand(productId);
        productService.deactivateProduct(command);
        return ResponseEntity.noContent().build();
    }

    @Override
    @GetMapping("/api/v1/products/{productId}/coupon-price")
    public ResponseEntity<ApiResponse<ProductCouponPriceResponse>> getCouponPrice(
        @UserId(required = false) final Long userId,
        @Positive @PathVariable("productId") final Long productId
    ) {
        final GetProductCouponPriceCommand command = commandConverter.toGetProductCouponPriceCommand(productId, userId);
        final ProductCouponPriceResult result = productService.getCouponPrice(command);
        final ProductCouponPriceResponse response = resultConverter.toCouponPriceResponse(result);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @Override
    @GetMapping("/api/v1/items")
    public ResponseEntity<ApiResponse<ProductListResponse>> getProducts(
        @Positive @RequestParam(value = "categoryId", required = false) final Long categoryId,
        @RequestParam(value = "sort", required = false) final String sort,
        @RequestParam(value = "cursor", required = false) final String cursor,
        @Positive @RequestParam(value = "limit", required = false) final Integer limit,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        @RequestParam(value = "publishedFrom", required = false) final LocalDate publishedFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @RequestParam(value = "publishedTo", required = false) final LocalDate publishedTo
    ) {
        final var command = commandConverter.toGetProductsCommand(categoryId, publishedFrom, publishedTo, sort, cursor, limit);
        final var result = productService.getProducts(command);
        final var response = resultConverter.toGetProductsResponse(result);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }
}
