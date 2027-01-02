package com.book.core.review.infrastructure.persistence.repository;

import com.book.core.order.domain.OrderStatus;
import com.book.core.review.application.port.ReviewOrderItemRepositoryPort;
import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

import static com.book.core.order.domain.QOrder.order;
import static com.book.core.order.domain.QOrderItem.orderItem;

@Repository
@RequiredArgsConstructor
class ReviewOrderItemRepositoryAdapter implements ReviewOrderItemRepositoryPort {
    private final JPAQueryFactory queryFactory;

    @Override
    public List<Long> findRecentOrderItemsForProduct(final Long userId, final Long productId, final LocalDateTime fromDate) {
        // 상품·회원 조건으로 잠그면 다른 회원의 주문까지 잠기므로, 후보를 먼저 찾고 기본 키로만 잠급니다.
        final List<Tuple> candidates = queryFactory.select(orderItem.id, order.id).from(orderItem).join(orderItem.order, order)
            .where(order.userId.eq(userId), order.paidAt.goe(fromDate), orderItem.productId.eq(productId)).fetch();
        if (candidates.isEmpty()) {
            return List.of();
        }
        // 환불과 같은 순서(주문 → 주문상품)로 잠그고, 잠근 행에서 최신 취소 상태를 확인합니다.
        final List<Long> orderIds = queryFactory.select(order.id).from(order)
            .where(order.id.in(candidates.stream().map((final Tuple row) -> row.get(order.id)).distinct().toList()),
                order.deletedAt.isNull(),
                order.status.in(OrderStatus.PAID, OrderStatus.PARTIAL_CANCELED))
            .orderBy(order.id.asc()).setLockMode(LockModeType.PESSIMISTIC_WRITE).fetch();
        if (orderIds.isEmpty()) {
            return List.of();
        }
        return queryFactory.select(orderItem.id).from(orderItem)
            .where(orderItem.id.in(candidates.stream().map((final Tuple row) -> row.get(orderItem.id)).toList()),
                orderItem.order.id.in(orderIds), orderItem.deletedAt.isNull(),
                orderItem.canceledQuantity.lt(orderItem.quantity.longValue()))
            .orderBy(orderItem.id.asc()).setLockMode(LockModeType.PESSIMISTIC_WRITE).fetch();
    }
}
