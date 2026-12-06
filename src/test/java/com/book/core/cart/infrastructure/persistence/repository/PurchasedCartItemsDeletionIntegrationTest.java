package com.book.core.cart.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.book.core.cart.application.command.AddCartItemCommand;
import com.book.core.cart.application.command.ModifyCartItemCommand;
import com.book.core.cart.application.usecase.AddCartItemUseCase;
import com.book.core.cart.application.usecase.ModifyCartItemUseCase;
import com.book.core.order.application.usecase.GetPaymentOrderUseCase;
import com.book.core.order.domain.Order;
import com.book.core.order.domain.OrderStatus;
import com.book.core.payment.application.port.PaymentRepositoryPort;
import com.book.core.payment.application.usecase.PostProcessPaymentUseCase;
import com.book.core.payment.domain.Payment;
import com.book.core.payment.domain.enums.PaymentMethod;
import com.book.core.payment.domain.enums.PaymentState;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 결제 후처리의 장바구니 차감이 사용자의 동시 장바구니 쓰기와 겹쳐도 구매 상품을 빼는지 실제 MySQL 잠금으로 확인합니다. */
@SpringBootTest
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class PurchasedCartItemsDeletionIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    AddCartItemUseCase add;

    @Autowired
    ModifyCartItemUseCase modify;

    @Autowired
    PostProcessPaymentUseCase postProcess;

    @MockitoBean
    PaymentRepositoryPort payments;

    @MockitoBean
    GetPaymentOrderUseCase paymentOrders;

    @Test
    void 경합이_없으면_결제_후처리가_구매_상품을_장바구니에서_뺀다() {
        final long userId = 1_500_000L;
        final long itemId = prepareCartWithPurchasedItem(userId);

        postProcess.execute(userId, "order-" + userId);

        assertThat(awaitDeleted(itemId)).isTrue();
    }

    @Test
    void 결제_후처리_중_같은_상품_수량을_바꿔도_구매_상품은_장바구니에서_빠진다() throws Exception {
        final long userId = 1_510_000L;
        final long itemId = prepareCartWithPurchasedItem(userId);

        holdCartThenPostProcess(() -> modify.execute(new ModifyCartItemCommand(userId, itemId, 3)), userId);

        assertThat(awaitDeleted(itemId)).as("구매 상품이 장바구니에서 빠졌는지").isTrue();
    }

    @Test
    void 결제_후처리_중_다른_상품을_담아도_구매_상품은_장바구니에서_빠진다() throws Exception {
        final long userId = 1_520_000L;
        final long itemId = prepareCartWithPurchasedItem(userId);
        final long otherProductId = userId + 4;
        createProduct(otherProductId);

        holdCartThenPostProcess(() -> add.execute(new AddCartItemCommand(userId, otherProductId, 1)), userId);

        assertThat(awaitDeleted(itemId)).as("구매 상품이 장바구니에서 빠졌는지").isTrue();
    }

    /** 장바구니(userId+1), 구매 상품(userId+2), 장바구니 항목(userId+3)을 만들고 그 상품의 결제 완료 주문을 준비합니다. */
    private long prepareCartWithPurchasedItem(final long userId) {
        final long cartId = userId + 1;
        final long productId = userId + 2;
        final long itemId = userId + 3;
        jdbc.update("INSERT INTO carts (id, user_id) VALUES (?, ?)", cartId, userId);
        createProduct(productId);
        jdbc.update("INSERT INTO cart_item (id, cart_id, product_id, quantity) VALUES (?, ?, ?, 1)", itemId, cartId, productId);
        final String orderKey = "order-" + userId;
        final Payment payment =
            new Payment(userId, 2L, BigDecimal.TEN, -1L, BigDecimal.ZERO, BigDecimal.ZERO, userId, BigDecimal.TEN, PaymentState.READY);
        payment.success("test-key", PaymentMethod.CARD, "test");
        final Order order = Order.create(userId, orderKey, null);
        order.addItem(productId, "책", "", "저자", BigDecimal.TEN, BigDecimal.TEN, 1);
        order.paid();
        when(payments.findById(userId)).thenReturn(Optional.of(payment));
        when(paymentOrders.execute(orderKey, OrderStatus.PAID)).thenReturn(order);
        return itemId;
    }

    /** 사용자 쓰기가 Cart 행 잠금을 쥔 채 커밋을 미루는 동안 결제 후처리가 그 잠금을 기다리게 한 뒤 사용자 쓰기를 커밋합니다. */
    private void holdCartThenPostProcess(final Runnable userWrite, final long userId) throws Exception {
        final CountDownLatch written = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        try (final ExecutorService executor = Executors.newSingleThreadExecutor()) {
            final Future<?> holder = executor.submit(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult((final TransactionStatus status) -> {
                    userWrite.run();
                    written.countDown();
                    await(release);
                }));
            await(written);
            final int waitsBefore = cartLockWaits();
            postProcess.execute(userId, "order-" + userId);
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (cartLockWaits() <= waitsBefore && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertThat(System.nanoTime()).as("결제 후처리가 Cart 행 잠금을 기다리는 것을 확인하지 못했습니다").isLessThan(deadline);
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        }
    }

    /**
     * Cart 버전 갱신 UPDATE를 실행 중인 연결 수를 셉니다. 사용자 쓰기는 커밋 대기 중이라 유휴 상태이므로 실행 중인 UPDATE는 잠금을 기다리는 요청입니다. 테스트
     * 계정에는 PROCESS 권한이 없어 root로 조회합니다.
     */
    private static int cartLockWaits() {
        try (final Connection connection = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
            final Statement statement = connection.createStatement();
            final ResultSet result = statement.executeQuery("""
                SELECT COUNT(*) FROM information_schema.PROCESSLIST
                WHERE user <> 'root' AND command = 'Query' AND info LIKE 'update carts%'
                """)) {
            result.next();
            return result.getInt(1);
        } catch (final SQLException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 비동기 결제 후처리가 끝날 시간을 준 뒤 삭제 여부를 확인합니다. */
    private boolean awaitDeleted(final long itemId) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!isDeleted(itemId) && System.nanoTime() < deadline) {
            try {
                Thread.sleep(50);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }
        return isDeleted(itemId);
    }

    private boolean isDeleted(final long itemId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM cart_item WHERE id = ?", Boolean.class, itemId));
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private void createProduct(final long productId) {
        jdbc.update("""
            INSERT INTO books (id, title, author, publisher, category, published_at)
            VALUES (?, '도서', '작가', '출판사', '소설', '2026-01-01')
            """, productId);
        jdbc.update("""
            INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price, stock_quantity)
            VALUES (?, ?, '상품', 20000, 18000, 10000, 500)
            """, productId, productId);
        jdbc.update("INSERT INTO product_inventory (product_id, on_hand_quantity) VALUES (?, ?)", productId, 500);
    }
}
