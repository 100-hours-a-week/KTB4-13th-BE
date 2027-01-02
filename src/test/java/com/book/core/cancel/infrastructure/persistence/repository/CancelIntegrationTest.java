package com.book.core.cancel.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.core.cancel.application.command.CancelCommand;
import com.book.core.cancel.application.command.PartialCancelCommand;
import com.book.core.cancel.application.port.CancelBalanceRepositoryPort;
import com.book.core.cancel.application.service.CancelService;
import com.book.core.cancel.domain.CancelAction;
import com.book.core.cancel.domain.CancelBalance;
import com.book.core.cancel.domain.PartialCancelAction;
import com.book.core.coupon.application.port.OwnedCouponRepositoryPort;
import com.book.core.coupon.domain.OwnedCoupon;
import com.book.core.coupon.domain.enums.CouponType;
import com.book.core.coupon.domain.enums.OwnedCouponStatus;
import com.book.core.onboarding.application.port.ProfileHistoryRepositoryPort;
import com.book.core.order.application.port.OrderRepositoryPort;
import com.book.core.order.domain.Order;
import com.book.core.order.domain.OrderStatus;
import com.book.core.payment.application.port.PaymentAttemptRepositoryPort;
import com.book.core.payment.application.port.PaymentRepositoryPort;
import com.book.core.payment.application.result.ApprovedPaymentResult;
import com.book.core.payment.application.usecase.CompletePaymentUseCase;
import com.book.core.payment.application.usecase.CreatePaymentUseCase;
import com.book.core.payment.domain.Payment;
import com.book.core.payment.domain.PaymentCoupon;
import com.book.core.payment.domain.PaymentDiscount;
import com.book.core.payment.domain.enums.PaymentMethod;
import com.book.core.payment.domain.enums.PaymentState;
import com.book.core.point.application.port.PointBalanceRepositoryPort;
import com.book.core.point.domain.PointBalance;
import com.book.core.review.application.command.AddReviewCommand;
import com.book.core.review.application.port.ReviewRepositoryPort;
import com.book.core.review.application.service.ReviewService;
import com.book.core.review.domain.ReviewContent;
import com.book.core.review.domain.ReviewTarget;
import com.book.core.review.domain.enums.ReviewTargetType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Tag("integration")
class CancelIntegrationTest {
    @Autowired
    private CancelService service;
    @Autowired
    private OrderRepositoryPort orders;
    @Autowired
    private PaymentRepositoryPort payments;
    @Autowired
    private PaymentAttemptRepositoryPort attempts;
    @Autowired
    private CreatePaymentUseCase createPayment;
    @Autowired
    private CompletePaymentUseCase completePayment;
    @Autowired
    private CancelBalanceRepositoryPort balances;
    @Autowired
    private PointBalanceRepositoryPort points;
    @Autowired
    private OwnedCouponRepositoryPort coupons;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ProfileHistoryRepositoryPort profileHistory;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private ReviewService reviewService;
    @Autowired
    private ReviewRepositoryPort reviews;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.book.core.payment.application.usecase.RequestPgCancelUseCase pg;

    @org.junit.jupiter.api.BeforeEach
    void stubPg() {
        org.mockito.Mockito
            .when(pg.execute(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
            .thenReturn(new com.book.core.payment.application.result.CanceledPaymentResult("test-cancel", java.time.OffsetDateTime.now()));
    }

    @Test
    void 주문_전체취소는_리뷰를_숨기고_포인트를_한번만_회수한다() {
        final long userId = 10031L;
        jdbc.update("INSERT INTO users (id, nickname) VALUES (?, ?)", userId, "환불리뷰" + userId);
        final Order order = fixture(userId, 3, false, false);
        final ReviewTarget target = new ReviewTarget(ReviewTargetType.PRODUCT, 1000000L + userId);
        final Long reviewId = addReview(userId, target);
        final CancelCommand command = new CancelCommand(userId, new CancelAction(order.key()), "review-full-refund");

        service.cancel(command);
        service.cancel(command);

        assertThat(reviews.findActiveById(reviewId)).isEmpty();
        assertThat(reviews.findByIdIncludingDeleted(reviewId)).isPresent();
        assertThat(reviews.countActiveReviews(target)).isZero();
        assertThat(reviewRecoveryCount(reviewId)).isEqualTo(1L);
    }

    @Test
    void 마지막_구매_수량을_환불할_때만_리뷰를_숨기고_기존_환불_리뷰는_유지한다() {
        final long userId = 10032L;
        jdbc.update("INSERT INTO users (id, nickname) VALUES (?, ?)", userId, "환불리뷰" + userId);
        final long previousUserId = 10033L;
        final Order order = fixture(userId, 3, false, false);
        final Order previousOrder = fixture(previousUserId, 3, false, false);
        final ReviewTarget target = new ReviewTarget(ReviewTargetType.PRODUCT, 1000000L + userId);
        final Long reviewId = addReview(userId, target);
        final Long previousReviewId =
            addReview(previousUserId, new ReviewTarget(ReviewTargetType.PRODUCT, 1000000L + previousUserId));
        jdbc.update("UPDATE orders SET status = 'CANCELED' WHERE id = ?", previousOrder.id());

        final Long itemId = itemId(order);
        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 1L), "review-partial"));
        assertThat(reviews.findActiveById(reviewId)).isPresent();
        assertThat(reviewRecoveryCount(reviewId)).isZero();

        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 2L), "review-final"));
        assertThat(reviews.findActiveById(reviewId)).isEmpty();
        assertThat(reviewRecoveryCount(reviewId)).isEqualTo(1L);
        assertThat(reviews.findActiveById(previousReviewId)).isPresent();
        assertThat(reviewRecoveryCount(previousReviewId)).isZero();
    }

    private Long addReview(final long userId, final ReviewTarget target) {
        return reviewService.addReview(new AddReviewCommand(userId, target, new ReviewContent(BigDecimal.valueOf(4), "구매 리뷰", false)));
    }

    private long reviewRecoveryCount(final Long reviewId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM point_recovery WHERE source_type = 'REVIEW' AND source_reference_id = ?",
            Long.class, reviewId);
    }

    @Test
    void 전체취소는_쿠폰_포인트_잔액_주문_취소내역과_거래이력을_같이_커밋한다() {
        final Order order = fixture(10001L, 5, true, true);
        service.cancel(new CancelCommand(10001L, new CancelAction(order.key()), "request"));
        assertThat(orders.findActiveOrderByKey(order.key()).orElseThrow().status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(balances.findByOrderId(order.id()).orElseThrow().totalCanceledAmount()).isEqualByComparingTo("50000");
        assertThat(coupons.findByUserIdAndCouponId(10001L, 10001L).orElseThrow().status()).isEqualTo(OwnedCouponStatus.ISSUED);
        assertThat(points.findByUserId(10001L).orElseThrow().balance()).isEqualByComparingTo("18000");
        assertThat(jdbc.queryForObject("select count(*) from `cancel` where order_id = ? and type = 'ALL'", Long.class, order.id()))
            .isEqualTo(1L);
        assertThat(
            jdbc.queryForObject("select count(*) from transaction_history where order_id = ? and type = 'CANCEL'", Long.class, order.id()))
            .isEqualTo(1L);

        assertThat(profileJobs(10001L)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select quantity from order_item where order_id = ?", Integer.class, order.id())).isEqualTo(5);
        assertThat(jdbc.queryForObject("select status from order_item where order_id = ?", String.class, order.id())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select canceled_quantity from order_item where order_id = ?", Long.class, order.id())).isZero();
    }

    @Test
    void 세번의_부분취소는_현금과_포인트를_배분하고_첫번만_적립포인트를_회수한다() {
        final Order order = fixture(10002L, 3, false, false);
        final Long itemId = itemId(order);
        final long[] paid = {10000, 5000, 0};
        final long[] point = {0, 5000, 10000};
        for (int i = 0; i < 3; i++) {
            service.partialCancel(
                new PartialCancelCommand(10002L, new PartialCancelAction(order.key(), itemId, 1L), UUID.randomUUID().toString()));
            assertThat(jdbc.queryForObject("select canceled_paid_amount from `cancel` where order_id = ? order by id desc limit 1",
                BigDecimal.class, order.id())).isEqualByComparingTo(BigDecimal.valueOf(paid[i]));
            assertThat(jdbc.queryForObject("select canceled_point_amount from `cancel` where order_id = ? order by id desc limit 1",
                BigDecimal.class, order.id())).isEqualByComparingTo(BigDecimal.valueOf(point[i]));
        }
        assertThat(orders.findActiveOrderByKey(order.key()).orElseThrow().status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(points.findByUserId(10002L).orElseThrow().balance()).isEqualByComparingTo("33000");
        assertThat(jdbc.queryForObject("select count(*) from point_history where user_id = ? and amount = -2000", Long.class, 10002L))
            .isEqualTo(1L);
        assertThat(jdbc.queryForObject("select canceled_quantity from order_item where id = ?", Long.class, itemId)).isEqualTo(3L);
        assertThat(balances.findByOrderId(order.id()).orElseThrow().cancellablePointAmount()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from transaction_history where order_id = ? and type = 'PARTIAL_CANCEL'",
            Long.class, order.id())).isEqualTo(3L);
    }

    @Test
    void 쿠폰_최소금액이_깨지는_부분취소에만_쿠폰을_복원한다() {
        final Order order = fixture(10003L, 5, true, true);
        final Long itemId = itemId(order);
        service.partialCancel(
            new PartialCancelCommand(10003L, new PartialCancelAction(order.key(), itemId, 1L), UUID.randomUUID().toString()));
        assertThat(coupons.findByUserIdAndCouponId(10003L, 10003L).orElseThrow().status()).isEqualTo(OwnedCouponStatus.USED);
        service.partialCancel(
            new PartialCancelCommand(10003L, new PartialCancelAction(order.key(), itemId, 1L), UUID.randomUUID().toString()));
        assertThat(coupons.findByUserIdAndCouponId(10003L, 10003L).orElseThrow().status()).isEqualTo(OwnedCouponStatus.ISSUED);
        assertThat(jdbc.queryForObject("select canceled_coupon_amount from `cancel` where order_id = ? order by id desc limit 1",
            BigDecimal.class, order.id())).isEqualByComparingTo("10000");
        service.partialCancel(
            new PartialCancelCommand(10003L, new PartialCancelAction(order.key(), itemId, 1L), UUID.randomUUID().toString()));
        assertThat(coupons.findByUserIdAndCouponId(10003L, 10003L).orElseThrow().usedCount()).isZero();
        assertThat(orders.findActiveOrderByKey(order.key()).orElseThrow().status()).isEqualTo(OrderStatus.PARTIAL_CANCELED);
    }

    @Test
    void 정률_쿠폰의_실제_할인액을_결제와_부분취소에_사용한다() {
        final long userId = 10009L;
        final long productId = 1000000L + userId;
        insertProduct(productId, 900000L + userId);
        jdbc.update(
            "INSERT INTO coupon (id, name, type, discount, max_use_count, min_order_amount, expired_at, created_at, updated_at, "
                + "total_quantity, issued_quantity, starts_at) VALUES (?, '취소 테스트', 'PERCENT_RATE', 0.10, 1, 75000, "
                + "TIMESTAMPADD(DAY, 7, CURRENT_TIMESTAMP), NOW(), NOW(), 100, 1, NOW())",
            userId);
        final Long ownedCouponId = coupons.save(new OwnedCoupon(userId, userId, OwnedCouponStatus.ISSUED, 1L, 0L)).id();
        points.save(new PointBalance(null, userId, BigDecimal.ZERO));

        final Order order = Order.create(userId, "test-cancel-" + UUID.randomUUID(), null);
        order.addItem(productId, "책", "", "저자", BigDecimal.valueOf(20000), BigDecimal.valueOf(20000), 5);
        orders.save(order);
        final PaymentCoupon coupon = new PaymentCoupon(ownedCouponId, CouponType.PERCENT_RATE, new BigDecimal("0.10"),
            BigDecimal.valueOf(75000), null, order.totalPrice(), Set.of(productId));
        final String requestHash = UUID.randomUUID().toString();
        createPayment.execute(order, userId, new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, ownedCouponId, BigDecimal.ZERO),
            requestHash, requestHash);
        final Payment payment = payments.findByOrderId(order.id()).orElseThrow();
        assertThat(payment.couponDiscount()).isEqualByComparingTo("10000");
        assertThat(payment.paidAmount()).isEqualByComparingTo("90000");

        final Long attemptId = attempts.findByRequestHash(requestHash).orElseThrow().id();
        completePayment.execute(order.key(), attemptId, new ApprovedPaymentResult("test-percent-pg", PaymentMethod.CARD, "test"));
        assertThat(balances.findByOrderId(order.id()).orElseThrow().cancellableCouponAmount()).isEqualByComparingTo("10000");
        assertThat(jdbc.queryForObject("select coupon_amount from transaction_history where order_id = ? and type = 'PAYMENT'",
            BigDecimal.class, order.id())).isEqualByComparingTo("10000");

        final Long itemId = itemId(order);
        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 1L), "first"));
        assertThat(balances.findByOrderId(order.id()).orElseThrow().cancellableCouponAmount()).isEqualByComparingTo("10000");
        assertThat(coupons.findByUserIdAndCouponId(userId, userId).orElseThrow().status()).isEqualTo(OwnedCouponStatus.USED);

        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 1L), "second"));
        assertThat(balances.findByOrderId(order.id()).orElseThrow().cancellableCouponAmount()).isEqualByComparingTo("0");
        assertThat(coupons.findByUserIdAndCouponId(userId, userId).orElseThrow().status()).isEqualTo(OwnedCouponStatus.ISSUED);
        assertThat(jdbc.queryForObject("select canceled_coupon_amount from `cancel` where order_id = ? order by id desc limit 1",
            BigDecimal.class, order.id())).isEqualByComparingTo("10000");
        assertThat(jdbc.queryForObject("select paid_amount from transaction_history where order_id = ? order by id desc limit 1",
            BigDecimal.class, order.id())).isEqualByComparingTo("10000");
    }

    @Test
    void 비대상_상품_취소는_쿠폰을_유지하고_대상_상품_취소는_남은_대상_금액으로_쿠폰을_깨뜨린다() {
        final long userId = 10010L;
        final long targetProductId = 1000000L + userId;
        final long otherProductId = 2000000L + userId;
        insertProduct(targetProductId, 900000L + userId);
        insertProduct(otherProductId, otherProductId);
        jdbc.update(
            "INSERT INTO coupon (id, name, type, discount, max_use_count, min_order_amount, expired_at, created_at, updated_at, "
                + "total_quantity, issued_quantity, starts_at) VALUES (?, '대상 취소 테스트', 'FIXED_AMOUNT', 1000, 1, 5000, "
                + "TIMESTAMPADD(DAY, 7, CURRENT_TIMESTAMP), NOW(), NOW(), 100, 1, NOW())",
            userId);
        final Long ownedCouponId = coupons.save(new OwnedCoupon(userId, userId, OwnedCouponStatus.ISSUED, 1L, 0L)).id();
        points.save(new PointBalance(null, userId, BigDecimal.ZERO));

        final Order order = Order.create(userId, "test-cancel-" + UUID.randomUUID(), null);
        order.addItem(targetProductId, "대상 책", "", "저자", BigDecimal.valueOf(10000), BigDecimal.valueOf(10000), 1);
        order.addItem(otherProductId, "비대상 책", "", "저자", BigDecimal.valueOf(90000), BigDecimal.valueOf(90000), 1);
        orders.save(order);
        final PaymentCoupon coupon = new PaymentCoupon(ownedCouponId, CouponType.FIXED_AMOUNT, BigDecimal.valueOf(1000),
            BigDecimal.valueOf(5000), null, BigDecimal.valueOf(10000), Set.of(targetProductId));
        final String requestHash = UUID.randomUUID().toString();
        createPayment.execute(order, userId, new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, ownedCouponId, BigDecimal.ZERO),
            requestHash, requestHash);
        final Long attemptId = attempts.findByRequestHash(requestHash).orElseThrow().id();
        completePayment.execute(order.key(), attemptId, new ApprovedPaymentResult("test-target-pg", PaymentMethod.CARD, "test"));
        final Long targetItemId = jdbc.queryForObject("select id from order_item where order_id = ? and product_id = ?", Long.class,
            order.id(), targetProductId);
        final Long otherItemId = jdbc.queryForObject("select id from order_item where order_id = ? and product_id = ?", Long.class,
            order.id(), otherProductId);
        assertThat(jdbc.queryForObject("select coupon_target from order_item where id = ?", Boolean.class, targetItemId)).isTrue();
        assertThat(jdbc.queryForObject("select coupon_target from order_item where id = ?", Boolean.class, otherItemId)).isFalse();

        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), otherItemId, 1L), "other"));
        assertThat(balances.findByOrderId(order.id()).orElseThrow().cancellableCouponAmount()).isEqualByComparingTo("1000");
        assertThat(coupons.findByUserIdAndCouponId(userId, userId).orElseThrow().status()).isEqualTo(OwnedCouponStatus.USED);

        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), targetItemId, 1L), "target"));
        assertThat(balances.findByOrderId(order.id()).orElseThrow().cancellableCouponAmount()).isEqualByComparingTo("0");
        assertThat(coupons.findByUserIdAndCouponId(userId, userId).orElseThrow().status()).isEqualTo(OwnedCouponStatus.ISSUED);
        assertThat(jdbc.queryForObject("select canceled_coupon_amount from `cancel` where order_id = ? order by id desc limit 1",
            BigDecimal.class, order.id())).isEqualByComparingTo("1000");
    }

    @Test
    void 쿠폰_복원_실패는_앞서_변경한_주문도_롤백하고_취소내역을_남기지_않는다() {
        final Order order = fixture(10004L, 5, true, false);
        assertThatThrownBy(() -> service.cancel(new CancelCommand(10004L, new CancelAction(order.key()), "request")))
            .isInstanceOf(CoreException.class);
        assertThat(orders.findActiveOrderByKey(order.key()).orElseThrow().status()).isEqualTo(OrderStatus.PAID);
        assertThat(balances.findByOrderId(order.id()).orElseThrow().totalCanceledAmount()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from `cancel` where order_id = ?", Long.class, order.id())).isZero();
    }

    @Test
    void 거래이력_저장실패는_쿠폰과_포인트_잔액과_취소내역까지_롤백한다() {
        final Order order = fixture(10005L, 5, true, true);
        jdbc.update("update payment set external_payment_key = null where order_id = ?", order.id());
        assertThatThrownBy(() -> service.cancel(new CancelCommand(10005L, new CancelAction(order.key()), "request")))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(orders.findActiveOrderByKey(order.key()).orElseThrow().status()).isEqualTo(OrderStatus.PAID);
        assertThat(coupons.findByUserIdAndCouponId(10005L, 10005L).orElseThrow().status()).isEqualTo(OwnedCouponStatus.USED);
        assertThat(points.findByUserId(10005L).orElseThrow().balance()).isEqualByComparingTo("20000");
        assertThat(balances.findByOrderId(order.id()).orElseThrow().totalCanceledAmount()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from `cancel` where order_id = ?", Long.class, order.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from point_history where user_id = ?", Long.class, 10005L)).isZero();
    }

    @Test
    void 다른_회원과_다른_주문의_상품은_취소할_수_없다() {
        final Order order = fixture(10006L, 3, false, false);
        final Order other = fixture(10007L, 3, false, false);
        assertThatThrownBy(() -> service.cancel(new CancelCommand(999L, new CancelAction(order.key()), "request")))
            .isInstanceOf(CoreException.class);
        assertThatThrownBy(() -> service.partialCancel(
            new PartialCancelCommand(10006L, new PartialCancelAction(order.key(), itemId(other), 1L), UUID.randomUUID().toString())))
            .isInstanceOf(CoreException.class);
        assertThat(jdbc.queryForObject("select count(*) from `cancel` where order_id = ?", Long.class, order.id())).isZero();
    }

    @Test
    void 부분취소_후_남은_도서만_추천_이력에_남고_갱신_작업은_사용자당_하나다() {
        final long userId = 10008L;
        final long otherProductId = 2010008L;
        insertProduct(otherProductId, otherProductId);
        final Order order = fixture(userId, 3, false, false, otherProductId);
        final Long itemId = order.items().getFirst().id();
        jdbc.update("update books set isbn13 = ? where id = ?", "9788900010002", 900000L + userId);
        jdbc.update("update books set isbn13 = ? where id = ?", "9788900010019", otherProductId);

        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 1L), "first"));
        assertThat(profileJobs(userId)).isEqualTo(1L);
        assertThat(profileHistory.findHistory(userId).purchasedIsbns()).containsExactlyInAnyOrder("9788900010002", "9788900010019");

        service.partialCancel(new PartialCancelCommand(userId, new PartialCancelAction(order.key(), itemId, 2L), "last"));
        assertThat(profileJobs(userId)).isEqualTo(1L);
        assertThat(profileHistory.findHistory(userId).purchasedIsbns()).containsExactly("9788900010019");
    }

    private long profileJobs(final long userId) {
        return jdbc.queryForObject("select count(*) from profile_sync_jobs where user_id = ?", Long.class, userId);
    }

    private Long itemId(final Order order) {
        return jdbc.queryForObject("select id from order_item where order_id = ?", Long.class, order.id());
    }

    private Order fixture(final Long userId, final int quantity, final boolean hasCoupon, final boolean couponUsed) {
        return fixture(userId, quantity, hasCoupon, couponUsed, null);
    }

    private void insertProduct(final long productId, final long bookId) {
        jdbc.update("INSERT INTO books (id, title, author, publisher, category, published_at) VALUES (?, ?, ?, ?, ?, ?)", bookId,
            "취소 테스트 도서", "저자", "출판사", "소설", "2026-01-01");
        jdbc.update(
            "INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price, stock_quantity) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
            productId, bookId, "취소 테스트 상품", BigDecimal.valueOf(10000), BigDecimal.valueOf(10000), BigDecimal.ZERO, 10);
    }

    private Order fixture(
        final Long userId,
        final int quantity,
        final boolean hasCoupon,
        final boolean couponUsed,
        final Long otherProductId
    ) {
        final long productId = 1000000L + userId;
        insertProduct(productId, 900000L + userId);
        return new TransactionTemplate(transactionManager).execute((final TransactionStatus status) -> {
            final Order order = Order.create(userId, "test-cancel-" + UUID.randomUUID(), null);
            order.addItem(productId, "책", "", "저자", BigDecimal.valueOf(10000), BigDecimal.valueOf(10000), quantity);
            if (otherProductId != null) {
                order.addItem(otherProductId, "다른 책", "", "저자", BigDecimal.valueOf(10000), BigDecimal.valueOf(10000), 1);
            }
            order.paid();
            orders.save(order);
            Long ownedCouponId = -1L;
            BigDecimal couponDiscount = BigDecimal.ZERO;
            BigDecimal usedPoint = BigDecimal.valueOf(15000);
            if (hasCoupon) {
                jdbc.update(
                    "INSERT INTO coupon (id, name, type, discount, max_use_count, min_order_amount, expired_at, created_at, updated_at, "
                        + "total_quantity, issued_quantity, starts_at) " + "VALUES (?, '취소 테스트', 'FIXED_AMOUNT', 10000, 1, 35000, "
                        + "TIMESTAMPADD(DAY, 7, CURRENT_TIMESTAMP), NOW(), NOW(), 100, 1, NOW())",
                    userId);
                OwnedCouponStatus couponStatus = OwnedCouponStatus.ISSUED;
                long usedCount = 0L;
                if (couponUsed) {
                    couponStatus = OwnedCouponStatus.USED;
                    usedCount = 1L;
                }
                ownedCouponId = coupons.save(new OwnedCoupon(userId, userId, couponStatus, 1L, usedCount)).id();
                couponDiscount = BigDecimal.valueOf(10000);
                usedPoint = BigDecimal.ZERO;
            }
            points.save(new PointBalance(null, userId, BigDecimal.valueOf(20000)));
            final BigDecimal paidAmount = order.totalPrice().subtract(couponDiscount).subtract(usedPoint);
            final Payment payment = new Payment(userId, order.id(), order.totalPrice(), ownedCouponId, couponDiscount, usedPoint, userId,
                paidAmount, PaymentState.READY);
            payment.success("test-pg", PaymentMethod.CARD, "test");
            payments.save(payment);
            balances.save(
                new CancelBalance(order.id(), paidAmount, usedPoint, couponDiscount, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            return order;
        });
    }
}
