package com.book.core.payment.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.order.application.usecase.LockPaymentOrderUseCase;
import com.book.core.order.domain.Order;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.payment.application.port.PgOperationRepositoryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class RecordPaymentFailureCallbackUseCase {
    private final LockPaymentOrderUseCase lockOrder;
    private final ValidatePaymentAttemptUseCase validateAttempt;
    private final ValidatePaymentUseCase validatePayment;
    private final FailPaymentUseCase failPayment;
    private final PgOperationRepositoryPort operations;
    private final ReleaseActivePaymentReservationUseCase releaseReservation;

    @Transactional
    public boolean execute(final Long userId, final String orderKey, final Long attemptId, final String code, final String message) {
        final Order order = lockOrder.execute(orderKey);
        if (!order.userId().equals(userId)) {
            throw new CoreException(ErrorCode.FORBIDDEN);
        }
        validateAttempt.execute(orderKey, attemptId);
        validatePayment.validateForFail(order.id());
        failPayment.execute(orderKey, code, message);
        if (operations.existsPending(orderKey)) {
            return true;
        }
        releaseReservation.execute(orderKey);
        return false;
    }
}
