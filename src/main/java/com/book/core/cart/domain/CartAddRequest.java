package com.book.core.cart.domain;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/** 처리된 담기 요청입니다. 같은 요청 키가 다시 오면 상품을 한 번 더 담지 않습니다. */
@Entity
@Table(name = "cart_add_requests")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Accessors(fluent = true)
public class CartAddRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cart_id", nullable = false, updatable = false)
    private Long cartId;

    @Column(name = "request_key", nullable = false, updatable = false, length = 100)
    private String requestKey;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(nullable = false, updatable = false)
    private Integer quantity;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public CartAddRequest(
        final Long cartId,
        final String requestKey,
        final Long productId,
        final Integer quantity,
        final LocalDateTime createdAt
    ) {
        this.cartId = cartId;
        this.requestKey = requestKey;
        this.productId = productId;
        this.quantity = quantity;
        this.createdAt = createdAt;
    }

    public void validateSameInput(final Long productId, final Integer quantity) {
        if (!this.productId.equals(productId) || !this.quantity.equals(quantity)) {
            throw new CoreException(ErrorCode.IDEMPOTENCY_CONFLICT);
        }
    }
}
