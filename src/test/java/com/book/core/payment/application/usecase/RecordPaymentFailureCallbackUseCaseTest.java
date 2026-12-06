package com.book.core.payment.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.core.order.application.usecase.LockPaymentOrderUseCase;
import com.book.core.order.domain.Order;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.payment.application.port.PgOperationRepositoryPort;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class RecordPaymentFailureCallbackUseCaseTest {
    private final LockPaymentOrderUseCase lock = mock(LockPaymentOrderUseCase.class);
    private final ValidatePaymentAttemptUseCase validateAttempt = mock(ValidatePaymentAttemptUseCase.class);
    private final ValidatePaymentUseCase validatePayment = mock(ValidatePaymentUseCase.class);
    private final FailPaymentUseCase fail = mock(FailPaymentUseCase.class);
    private final PgOperationRepositoryPort operations = mock(PgOperationRepositoryPort.class);
    private final ReleaseActivePaymentReservationUseCase release = mock(ReleaseActivePaymentReservationUseCase.class);
    private final RecordPaymentFailureCallbackUseCase useCase =
        new RecordPaymentFailureCallbackUseCase(lock, validateAttempt, validatePayment, fail, operations, release);

    @Test
    void 미확정_승인_작업이_없으면_실패한_시도의_예약을_해제한다() {
        final Order order = Order.create(1L, "order", null);
        ReflectionTestUtils.setField(order, "id", 2L);
        when(lock.execute("order")).thenReturn(order);

        assertThat(useCase.execute(1L, "order", 4L, "FAIL", "failure")).isFalse();

        verify(validateAttempt).execute("order", 4L);
        verify(validatePayment).validateForFail(2L);
        verify(fail).execute("order", "FAIL", "failure");
        verify(release).execute("order");
    }

    @Test
    void 다른_회원의_실패_콜백은_잠금_안에서_거부하고_기록을_변경하지_않는다() {
        final Order order = Order.create(1L, "order", null);
        when(lock.execute("order")).thenReturn(order);

        assertThatThrownBy(() -> useCase.execute(2L, "order", 4L, "FAIL", "failure")).isInstanceOfSatisfying(CoreException.class,
            error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verifyNoInteractions(validateAttempt, validatePayment, fail, operations, release);
    }

    @Test
    void 미확정_승인_작업이_있으면_예약을_유지한다() {
        when(lock.execute("order")).thenReturn(Order.create(1L, "order", null));
        when(operations.existsPending("order")).thenReturn(true);

        assertThat(useCase.execute(1L, "order", 4L, "FAIL", "failure")).isTrue();

        verifyNoInteractions(release);
    }
}
