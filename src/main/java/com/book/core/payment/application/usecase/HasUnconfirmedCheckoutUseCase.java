package com.book.core.payment.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.payment.application.port.PaymentAttemptRepositoryPort;
import com.book.core.payment.application.port.PaymentRepositoryPort;
import com.book.core.payment.application.port.PgOperationRepositoryPort;
import com.book.core.payment.domain.Payment;
import com.book.core.payment.domain.PgOperation;
import com.book.core.payment.domain.PgOperationType;
import com.book.core.payment.domain.enums.PaymentState;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Detects checkouts whose external result cannot be ruled out under the caller's order lock. */
@UseCase
@RequiredArgsConstructor
@Slf4j
public class HasUnconfirmedCheckoutUseCase {
    private final PaymentRepositoryPort payments;
    private final PaymentAttemptRepositoryPort attempts;
    private final PgOperationRepositoryPort operations;

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean execute(final Long orderId) {
        final var payment = payments.findByOrderId(orderId);
        if (payment.isEmpty() || payment.get().state() != PaymentState.READY || payment.get().paidAmount().signum() == 0) {
            return false;
        }
        // New attempts always persist the approval operation under the order lock before calling the PG.
        return attempts.findLatestByPaymentId(payment.get().id()).isEmpty();
    }

    /** Records an unresolved expired checkout while the caller holds the order lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireReview(final String orderKey, final Long orderId) {
        if (operations.existsPending(orderKey)) {
            return;
        }
        final Optional<Payment> payment = payments.findByOrderId(orderId);
        if (payment.isEmpty() || payment.get().state() != PaymentState.READY || payment.get().paidAmount().signum() <= 0) {
            return;
        }
        if (attempts.findLatestByPaymentId(payment.get().id()).isPresent()) {
            return;
        }
        final String hash = PgOperation.hash("unidentified-legacy-payment:" + payment.get().id());
        if (operations.findByRequestHash(hash).isPresent()) {
            return;
        }
        final PgOperation operation = new PgOperation(orderKey, hash, hash, PgOperationType.APPROVE);
        operation.markUncertain(Instant.now());
        operation.requireReview();
        operations.save(operation);
        log.error("[PAYMENT] 만료된 주문의 결제 결과를 확인할 수 없어 운영 확인이 필요합니다.");
    }
}
