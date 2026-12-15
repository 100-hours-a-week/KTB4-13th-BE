package com.book.core.product.api;

import com.book.core.product.api.converter.ProductAdminCommandConverter;
import com.book.core.product.api.spec.ProductAdminControllerSpec;
import com.book.core.product.application.service.ProductAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class ProductAdminController implements ProductAdminControllerSpec {
    private final ProductAdminService service;
    private final ProductAdminCommandConverter converter;

    @Override
    @DeleteMapping("/admin-api/v1/products/{productId}")
    public ResponseEntity<Void> deactivateProduct(@PathVariable("productId") final Long productId) {
        service.deactivateProduct(converter.toDeactivateProductCommand(productId));
        return ResponseEntity.noContent().build();
    }

    @Override
    @DeleteMapping("/admin-api/v1/books/{bookId}")
    public ResponseEntity<Void> deactivateBook(@PathVariable("bookId") final Long bookId) {
        service.deactivateBook(converter.toDeactivateBookCommand(bookId));
        return ResponseEntity.noContent().build();
    }
}
