package com.book.core.order.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.core.order.application.port.OrderRepositoryPort;
import com.book.core.order.domain.Order;
import com.book.core.order.domain.OrderItem;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MarkOrderCouponTargetsUseCaseTest {
    private final OrderRepositoryPort orders = mock(OrderRepositoryPort.class);
    private final MarkOrderCouponTargetsUseCase useCase = new MarkOrderCouponTargetsUseCase(orders);

    @Test
    void 주문상품별_쿠폰_대상_여부를_기록한다() {
        final Order order = Order.create(1L, "order", null);
        order.addItem(10L, "대상 책", "", "저자", BigDecimal.valueOf(10000), BigDecimal.valueOf(10000), 1);
        order.addItem(20L, "비대상 책", "", "저자", BigDecimal.valueOf(90000), BigDecimal.valueOf(90000), 1);
        when(orders.findActiveOrderByKey("order")).thenReturn(Optional.of(order));

        useCase.execute("order", Set.of(10L));

        assertThat(order.items()).extracting(OrderItem::couponTarget).containsExactly(true, false);
    }

    @Test
    void 주문이_없으면_업무_오류를_전파한다() {
        when(orders.findActiveOrderByKey("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> useCase.execute("missing", Set.of())).isInstanceOf(CoreException.class);
    }
}
