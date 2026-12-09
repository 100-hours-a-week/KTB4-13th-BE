package com.book.core.cart.api;

import com.book.common.config.security.UserId;
import com.book.common.response.ApiResponse;
import com.book.core.cart.api.converter.CartCommandConverter;
import com.book.core.cart.api.converter.CartResultConverter;
import com.book.core.cart.api.request.AddCartItemRequest;
import com.book.core.cart.api.request.DeleteCartItemsRequest;
import com.book.core.cart.api.request.ModifyCartItemRequest;
import com.book.core.cart.api.response.CartResponse;
import com.book.core.cart.api.spec.CartControllerSpec;
import com.book.core.cart.application.command.AddCartItemCommand;
import com.book.core.cart.application.command.DeleteCartItemCommand;
import com.book.core.cart.application.command.DeleteCartItemsCommand;
import com.book.core.cart.application.command.GetCartCommand;
import com.book.core.cart.application.command.ModifyCartItemCommand;
import com.book.core.cart.application.service.CartService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/cart")
class CartController implements CartControllerSpec {
    private final CartService cartService;
    private final CartCommandConverter commandConverter;
    private final CartResultConverter resultConverter;

    @Override
    @PostMapping("/items")
    public ResponseEntity<ApiResponse<Void>> addCartItem(
        @UserId final Long userId,
        @Valid @RequestBody final AddCartItemRequest request,
        @RequestHeader(name = "Idempotency-Key", required = false) @Pattern(regexp = "[A-Za-z0-9_-]{1,100}") final String requestKey
    ) {
        final AddCartItemCommand command = commandConverter.toAddCartItemCommand(userId, request, requestKey);
        cartService.addCartItem(command);
        return ResponseEntity.ok(ApiResponse.ok());
    }

    @Override
    @PutMapping("/items/{cartItemId}")
    public ResponseEntity<ApiResponse<Void>> modifyCartItem(
        @UserId final Long userId,
        @Positive @PathVariable("cartItemId") final Long cartItemId,
        @Valid @RequestBody final ModifyCartItemRequest request
    ) {
        final ModifyCartItemCommand command = commandConverter.toModifyCartItemCommand(userId, cartItemId, request);
        cartService.modifyCartItem(command);
        return ResponseEntity.ok(ApiResponse.ok());
    }

    @Override
    @DeleteMapping("/items/{cartItemId}")
    public ResponseEntity<ApiResponse<Void>> deleteCartItem(
        @UserId final Long userId,
        @Positive @PathVariable("cartItemId") final Long cartItemId
    ) {
        final DeleteCartItemCommand command = commandConverter.toDeleteCartItemCommand(userId, cartItemId);
        cartService.deleteCartItem(command);
        return ResponseEntity.ok(ApiResponse.ok());
    }

    @Override
    @DeleteMapping("/items")
    public ResponseEntity<ApiResponse<Void>> deleteCartItems(
        @UserId final Long userId,
        @Valid @RequestBody final DeleteCartItemsRequest request
    ) {
        final DeleteCartItemsCommand command = commandConverter.toDeleteCartItemsCommand(userId, request);
        cartService.deleteCartItems(command);
        return ResponseEntity.ok(ApiResponse.ok());
    }

    @Override
    @GetMapping
    public ResponseEntity<ApiResponse<CartResponse>> getCart(@UserId final Long userId) {
        final GetCartCommand command = commandConverter.toGetCartCommand(userId);
        final CartResponse cartResponse = resultConverter.toGetCartResponse(cartService.getCart(command));
        return ResponseEntity.ok(ApiResponse.ok(cartResponse));
    }
}
