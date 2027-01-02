package com.book.core.review.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.cancel.application.command.CancelCommand;
import com.book.core.cancel.application.command.PartialCancelCommand;
import com.book.core.cancel.application.port.CancelBalanceRepositoryPort;
import com.book.core.cancel.application.service.CancelService;
import com.book.core.cancel.domain.CancelAction;
import com.book.core.cancel.domain.CancelBalance;
import com.book.core.cancel.domain.PartialCancelAction;
import com.book.core.order.application.port.OrderRepositoryPort;
import com.book.core.order.domain.Order;
import com.book.core.payment.application.port.PaymentRepositoryPort;
import com.book.core.payment.application.result.CanceledPaymentResult;
import com.book.core.payment.application.usecase.RequestPgCancelUseCase;
import com.book.core.payment.domain.Payment;
import com.book.core.payment.domain.enums.PaymentMethod;
import com.book.core.payment.domain.enums.PaymentState;
import com.book.core.point.application.port.PointBalanceRepositoryPort;
import com.book.core.point.domain.PointBalance;
import com.book.core.review.application.command.AddReviewCommand;
import com.book.core.review.application.service.ReviewService;
import com.book.core.review.domain.ReviewContent;
import com.book.core.review.domain.ReviewTarget;
import com.book.core.review.domain.enums.ReviewTargetType;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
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

@SpringBootTest
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class ReviewRefundConcurrencyMySqlIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Autowired
    private CancelService cancelService;
    @Autowired
    private ReviewService reviewService;
    @Autowired
    private OrderRepositoryPort orders;
    @Autowired
    private PaymentRepositoryPort payments;
    @Autowired
    private CancelBalanceRepositoryPort balances;
    @Autowired
    private PointBalanceRepositoryPort points;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoBean
    private RequestPgCancelUseCase pg;

    @BeforeEach
    void approvePgCancel() {
        when(pg.execute(any(), any(), any(), any(), any())).thenReturn(new CanceledPaymentResult("test-cancel", OffsetDateTime.now()));
    }

    @Test
    void 전체취소가_커밋되기_전에_시작한_리뷰_등록은_취소를_기다린_뒤_거절한다() throws Exception {
        final long userId = 7_331_001L;
        final Order order = purchase(userId, insertProduct(userId));
        final CancelCommand command = new CancelCommand(userId, new CancelAction(order.key()), "race-full");

        assertReviewRejectedAfter(userId, () -> cancelService.cancel(command));

        assertThat(orderStatus(order)).isEqualTo("CANCELED");
    }

    @Test
    void 마지막_수량_취소가_커밋되기_전에_시작한_리뷰_등록은_취소를_기다린_뒤_거절한다() throws Exception {
        final long userId = 7_331_002L;
        final Order order = purchase(userId, insertProduct(userId));
        final Long itemId = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, order.id());
        final PartialCancelCommand command =
            new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 1L), "race-partial");

        assertReviewRejectedAfter(userId, () -> cancelService.partialCancel(command));

        assertThat(orderStatus(order)).isEqualTo("CANCELED");
    }

    @Test
    void 리뷰_등록이_커밋되기_전에_시작한_전체취소는_등록된_리뷰와_포인트를_회수한다() throws Exception {
        final long userId = 7_331_003L;
        final Order order = purchase(userId, insertProduct(userId));
        final CancelCommand command = new CancelCommand(userId, new CancelAction(order.key()), "race-review-first");

        runWhileFirstIsUncommitted(() -> addReview(userId, userId), () -> cancelService.cancel(command));

        assertThat(orderStatus(order)).isEqualTo("CANCELED");
        assertThat(activeReviewCount(userId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM point_recovery WHERE user_id = ? AND source_type = 'REVIEW'", Long.class,
            userId)).isEqualTo(1L);
    }

    @Test
    void 같은_구매의_리뷰를_동시에_등록하면_하나만_저장하고_나머지는_업무_오류로_거절한다() throws Exception {
        final long userId = 7_331_004L;
        purchase(userId, insertProduct(userId));

        assertThatThrownBy(() -> runWhileFirstIsUncommitted(() -> addReview(userId, userId), () -> addReview(userId, userId)))
            .isInstanceOfSatisfying(CoreException.class,
                (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.REVIEW_HAS_NOT_ORDER));

        assertThat(activeReviewCount(userId)).isEqualTo(1L);
    }

    @Test
    void 같은_상품을_구매한_다른_회원의_리뷰_등록은_기다리지_않는다() throws Exception {
        final long firstUserId = 7_331_005L;
        final long secondUserId = 7_331_006L;
        final long productId = insertProduct(firstUserId);
        purchase(firstUserId, productId);
        purchase(secondUserId, productId);

        try (final ExecutorService executor = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult((final TransactionStatus status) -> {
                addReview(firstUserId, productId);
                final Future<Long> second = executor.submit(() -> addReview(secondUserId, productId));
                assertThat(second).succeedsWithin(5, TimeUnit.SECONDS);
            });
        }

        assertThat(activeReviewCount(firstUserId)).isEqualTo(1L);
        assertThat(activeReviewCount(secondUserId)).isEqualTo(1L);
    }

    private void assertReviewRejectedAfter(final long userId, final Supplier<Long> cancel) {
        assertThatThrownBy(() -> runWhileFirstIsUncommitted(cancel, () -> addReview(userId, userId)))
            .isInstanceOfSatisfying(CoreException.class,
                (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.REVIEW_HAS_NOT_ORDER));
        assertThat(activeReviewCount(userId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM point_history WHERE user_id = ? AND type = 'REVIEW'", Long.class, userId))
            .isZero();
    }

    /** 첫 작업을 커밋 직전에 멈추고, 둘째 작업이 잠금을 기다리기 시작하면 첫 작업을 커밋한다. */
    private void runWhileFirstIsUncommitted(final Supplier<Long> first, final Supplier<Long> second) throws Exception {
        final CountDownLatch firstDone = new CountDownLatch(1);
        final CountDownLatch commitFirst = new CountDownLatch(1);
        try (final ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<?> firstResult =
                executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult((final TransactionStatus status) -> {
                    first.get();
                    firstDone.countDown();
                    await(commitFirst);
                }));
            final Future<Long> secondResult;
            try {
                assertThat(firstDone.await(20, TimeUnit.SECONDS)).isTrue();
                secondResult = executor.submit(second::get);
                awaitLockWait();
            } finally {
                commitFirst.countDown();
            }
            firstResult.get(20, TimeUnit.SECONDS);
            try {
                secondResult.get(20, TimeUnit.SECONDS);
            } catch (final ExecutionException exception) {
                if (exception.getCause() instanceof final RuntimeException cause) {
                    throw cause;
                }
                throw exception;
            }
        }
    }

    private void awaitLockWait() throws SQLException, InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        try (final Connection connection = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
            final Statement statement = connection.createStatement()) {
            while (System.nanoTime() < deadline) {
                try (final ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM performance_schema.data_lock_waits")) {
                    result.next();
                    if (result.getInt(1) > 0) {
                        return;
                    }
                }
                TimeUnit.MILLISECONDS.sleep(20);
            }
        }
        throw new AssertionError("둘째 작업의 잠금 대기를 확인하지 못했습니다.");
    }

    private void await(final CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("동시 처리 대기 시간이 초과되었습니다.");
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("동시 처리 대기 중 인터럽트가 발생했습니다.", exception);
        }
    }

    private Long addReview(final long userId, final long productId) {
        return reviewService.addReview(new AddReviewCommand(userId, new ReviewTarget(ReviewTargetType.PRODUCT, productId),
            new ReviewContent(BigDecimal.valueOf(4), "구매 리뷰", false)));
    }

    private Long activeReviewCount(final long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reviews WHERE user_id = ? AND deleted_at IS NULL", Long.class, userId);
    }

    private String orderStatus(final Order order) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id());
    }

    private long insertProduct(final long id) {
        jdbc.update("INSERT INTO books (id, title, author, publisher, category, published_at) VALUES (?, ?, ?, ?, ?, ?)", id, "동시성 테스트 도서",
            "저자", "출판사", "소설", "2026-01-01");
        jdbc.update("INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price, stock_quantity) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?)", id, id, "동시성 테스트 상품", 10000, 10000, 0, 10);
        return id;
    }

    private Order purchase(final long userId, final long productId) {
        jdbc.update("INSERT INTO users (id, nickname) VALUES (?, ?)", userId, "환불경합" + userId);
        return new TransactionTemplate(transactions).execute((final TransactionStatus status) -> {
            final BigDecimal price = BigDecimal.valueOf(10000);
            final Order order = Order.create(userId, "review-race-" + UUID.randomUUID(), null);
            order.addItem(productId, "책", "", "저자", price, price, 1);
            order.paid();
            orders.save(order);
            points.save(new PointBalance(null, userId, BigDecimal.ZERO));
            final Payment payment =
                new Payment(userId, order.id(), price, -1L, BigDecimal.ZERO, BigDecimal.ZERO, userId, price, PaymentState.READY);
            payment.success("test-pg-" + userId, PaymentMethod.CARD, "test");
            payments.save(payment);
            balances.save(new CancelBalance(order.id(), price, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO));
            return order;
        });
    }
}
