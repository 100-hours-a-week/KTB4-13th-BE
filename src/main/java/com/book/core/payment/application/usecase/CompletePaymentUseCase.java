package com.book.core.payment.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.cancel.application.usecase.CreateCancelBalanceUseCase;
import com.book.core.coupon.application.usecase.UseOwnedCouponUseCase;
import com.book.core.onboarding.application.usecase.RequestProfileSyncUseCase;
import com.book.core.order.application.usecase.GetPaymentOrderUseCase;
import com.book.core.order.domain.Order;
import com.book.core.order.domain.OrderStatus;
import com.book.core.payment.application.port.PaymentHistoryRepositoryPort;
import com.book.core.payment.application.port.PaymentAttemptRepositoryPort;
import com.book.core.payment.application.port.PaymentRepositoryPort;
import com.book.core.payment.domain.Payment;
import com.book.core.payment.domain.PaymentHistory;
import com.book.core.payment.application.result.ApprovedPaymentResult;
import com.book.core.payment.domain.enums.TransactionType;
import com.book.core.product.application.command.ProductQuantitiesCommand;
import com.book.core.product.application.usecase.CompleteProductInventoryUseCase;
import com.book.core.point.application.usecase.ConfirmPaymentPointsUseCase;
import com.book.core.point.application.usecase.EarnPointUseCase;
import com.book.core.point.domain.PointAmount;
import com.book.core.point.domain.enums.PointType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
@Slf4j
public class CompletePaymentUseCase {
    private final PaymentRepositoryPort paymentRepository;
    private final CompleteProductInventoryUseCase completeProductInventory;
    private final GetPaymentOrderUseCase getPaymentOrderUseCase;
    private final UseOwnedCouponUseCase useOwnedCouponUseCase;
    private final ConfirmPaymentPointsUseCase confirmPoints;
    private final ValidatePaymentAttemptUseCase validateAttempt;
    private final PaymentAttemptRepositoryPort attempts;
    private final EarnPointUseCase earnPointUseCase;
    private final CreateCancelBalanceUseCase createCancelBalanceUseCase;
    private final PaymentHistoryRepositoryPort paymentHistoryRepository;
    private final RequestProfileSyncUseCase requestProfileSync;

    @Transactional
    public Long execute(final String orderKey, final Long attemptId, final ApprovedPaymentResult approval) {
        validateAttempt.execute(orderKey, attemptId);
        final Order order = getPaymentOrderUseCase.execute(orderKey, OrderStatus.CREATED);
        final Payment payment = paymentRepository.findByOrderId(order.id()).orElseThrow(() -> new CoreException(ErrorCode.NOT_FOUND_DATA));
        confirmPoints.execute(payment.userId(), attemptId);
        if (order.hasReservation()) {
            completeProductInventory.execute(new ProductQuantitiesCommand(order.reservedQuantities()));
        }
        payment.success(approval.paymentKey(), approval.method(), approval.approveCode());
        order.paid();
        if (payment.hasAppliedCoupon()) {
            useOwnedCouponUseCase.execute(payment.ownedCouponId());
        }
        earnPointUseCase.execute(payment.userId(), PointType.PAYMENT, payment.id(), PointAmount.PAYMENT);
        createCancelBalanceUseCase.execute(order.id(), payment.paidAmount(), payment.usedPoint(), payment.couponDiscount());
        paymentHistoryRepository.save(new PaymentHistory(TransactionType.PAYMENT, payment.userId(), payment.orderId(), payment.id(),
            approval.paymentKey(), payment.paidAmount(), payment.usedPoint(), payment.couponDiscount(), "결제 성공", payment.paidAt()));
        attempts.findById(attemptId).orElseThrow(() -> new CoreException(ErrorCode.PG_REVIEW_REQUIRED)).complete();
        requestProfileSync.execute(order.userId());
        log.atInfo().addKeyValue("paymentId", payment.id()).addKeyValue("orderId", order.id())
            .log("[PAYMENT] 결제 승인 처리를 마쳤습니다. paymentId={}, orderId={}", payment.id(), order.id());
        return payment.id();
    }
}
