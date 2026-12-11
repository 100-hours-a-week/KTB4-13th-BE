package com.book.core.order.domain;

import com.book.common.domain.BaseTimeEntity;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import org.hibernate.annotations.BatchSize;

@Entity
@Table(name = "orders")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Accessors(fluent = true)
public class Order extends BaseTimeEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "`key`", unique = true, length = 255)
    private String key;

    @Column(name = "total_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OrderStatus status;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = true, cascade = CascadeType.PERSIST)
    @JoinColumn(name = "address_id", nullable = true)
    private OrderAddress address;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    @BatchSize(size = 100)
    private List<OrderItem> items = new ArrayList<>();

    private Order(final Long userId, final String key, final OrderAddress address) {
        if (userId == null || userId <= 0 || key == null || key.isBlank()) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        this.userId = userId;
        this.key = key;
        this.address = address;
        this.totalPrice = BigDecimal.ZERO;
        this.status = OrderStatus.CREATED;
    }

    public static Order create(final Long userId, final String key, final OrderAddress address) {
        return new Order(userId, key, address);
    }

    public void addItem(
        final Long productId,
        final String itemName,
        final String thumbnailUrl,
        final String author,
        final BigDecimal salePrice,
        final BigDecimal unitPrice,
        final Integer quantity
    ) {
        final OrderItem orderItem = OrderItem.created(this, productId, itemName, thumbnailUrl, author, salePrice, unitPrice, quantity);
        this.items.add(orderItem);
        this.totalPrice = this.totalPrice.add(orderItem.totalPrice());
    }

    public void reserveUntil(final LocalDateTime expiresAt) {
        if (status != OrderStatus.CREATED || expiresAt == null || this.expiresAt != null) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        this.expiresAt = expiresAt;
    }

    public boolean hasReservation() {
        return expiresAt != null;
    }

    public boolean expire(final LocalDateTime now) {
        if (status != OrderStatus.CREATED || !hasReservation() || expiresAt.isAfter(now)) {
            return false;
        }
        status = OrderStatus.EXPIRED;
        return true;
    }

    public Map<Long, Integer> reservedQuantities() {
        if (!hasReservation()) {
            return Map.of();
        }
        return items.stream().collect(Collectors.toMap(OrderItem::productId, OrderItem::quantity, Integer::sum));
    }

    public void paid() {
        status = OrderStatus.PAID;
        paidAt = LocalDateTime.now();
        items.forEach(OrderItem::paid);
    }

    public void canceled() {
        status = OrderStatus.CANCELED;
    }

    public void partialCanceled() {
        status = OrderStatus.PARTIAL_CANCELED;
    }

    public void cancel() {
        if (status != OrderStatus.CREATED || items.stream().anyMatch(item -> item.status() != OrderItemStatus.CREATED)) {
            throw new CoreException(ErrorCode.ORDER_CANNOT_BE_CANCELED);
        }
        items.forEach(OrderItem::cancel);
        status = OrderStatus.CANCELED;
        canceledAt = LocalDateTime.now();
    }

    /** 결제에 사용한 쿠폰의 대상 상품을 주문상품별로 기록한다. 쿠폰을 사용하지 않으면 모든 주문상품이 비대상이다. */
    public void markCouponTargets(final Set<Long> couponTargetProductIds) {
        items.forEach((final OrderItem item) -> item.markCouponTarget(couponTargetProductIds.contains(item.productId())));
    }

    /** 주어진 쿠폰 대상 상품에 해당하는 주문상품 금액(주문 시점 단가 × 수량) 합계를 반환한다. */
    public BigDecimal couponTargetAmount(final Set<Long> couponTargetProductIds) {
        return items.stream().filter((final OrderItem item) -> couponTargetProductIds.contains(item.productId()))
            .map(OrderItem::totalPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** 결제 시점 쿠폰 대상 주문상품의 남은 금액 합계를 반환한다. 대상 여부를 기록하지 않은 이전 주문이면 비어 있다. */
    public Optional<BigDecimal> remainingCouponTargetAmount() {
        if (items.stream().anyMatch((final OrderItem item) -> item.couponTarget() == null)) {
            return Optional.empty();
        }
        return Optional.of(items.stream().filter(OrderItem::couponTarget).map(OrderItem::remainingAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    public List<OrderItem> items() {
        return List.copyOf(items);
    }

    /** 주문 당시 저장한 첫 번째 주문상품(ID 오름차순)을 대표 상품으로 반환합니다. 취소 여부와 무관합니다. */
    public OrderItem representativeItem() {
        if (items.isEmpty()) {
            throw new CoreException(ErrorCode.ORDER_DATA_INCONSISTENT);
        }
        return items.getFirst();
    }
}
