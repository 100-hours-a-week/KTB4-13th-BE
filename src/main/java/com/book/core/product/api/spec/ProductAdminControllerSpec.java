package com.book.core.product.api.spec;

import com.book.common.api.RequiresSecurity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.ResponseEntity;

@RequiresSecurity
public interface ProductAdminControllerSpec {
    @Operation(summary = "상품 비활성화")
    @ApiResponse(responseCode = "204", description = "상품 비활성화 완료")
    @ApiResponse(responseCode = "503", description = "상품 표시 캐시 무효화 불가")
    ResponseEntity<Void> deactivateProduct(Long productId);

    @Operation(summary = "도서 비활성화")
    @ApiResponse(responseCode = "204", description = "도서 비활성화 완료")
    @ApiResponse(responseCode = "503", description = "상품 표시 캐시 무효화 불가")
    ResponseEntity<Void> deactivateBook(Long bookId);
}
