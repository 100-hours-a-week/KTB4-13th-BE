package com.book.core.order.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.order.application.port.OrderRepositoryPort;
import com.book.core.order.domain.Order;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

/** 결제에 사용한 쿠폰의 대상 여부를 주문상품별로 기록한다. */
@UseCase
@RequiredArgsConstructor
public class MarkOrderCouponTargetsUseCase {
    private final OrderRepositoryPort orderRepository;

    @Transactional
    public void execute(final String orderKey, final Set<Long> couponTargetProductIds) {
        final Order order = orderRepository.findActiveOrderByKey(orderKey).orElseThrow(() -> new CoreException(ErrorCode.ORDER_NOT_FOUND));
        order.markCouponTargets(couponTargetProductIds);
    }
}
