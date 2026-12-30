package com.book.core.notification.application.usecase;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import java.time.LocalDateTime;
import java.util.Optional;
import com.book.core.notification.application.result.PriceAlertJob;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.core.notification.application.command.CreateNotificationCommand;
import com.book.core.notification.application.port.PriceAlertRepositoryPort;
import com.book.core.notification.application.event.NotificationCreatedEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.book.core.notification.application.port.NotificationRepositoryPort;
import com.book.core.notification.domain.Notification;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CreateNotificationUseCaseTest {
    @Mock
    NotificationRepositoryPort repository;
    @Mock
    ApplicationEventPublisher eventPublisher;
    @Mock
    private PriceAlertRepositoryPort jobs;
    @InjectMocks
    CreateNotificationUseCase useCase;

    @Test
    void 발송을_재실행해도_저장과_이벤트_발행은_한_번이다() {
        final PriceAlertJob job = new PriceAlertJob(1L, LocalDateTime.now(), 42L, 2L, 0);
        final Optional<CreateNotificationCommand> message = Optional.of(new CreateNotificationCommand(42L, "제목", "본문"));
        final Notification saved = new Notification(42L, "제목", "본문");
        ReflectionTestUtils.setField(saved, "id", 100L);
        when(repository.save(any())).thenReturn(saved);
        when(jobs.complete(job, "SENT")).thenReturn(true, false);
        assertThat(useCase.finishPriceAlert(job, message)).isTrue();
        assertThat(useCase.finishPriceAlert(job, message)).isFalse();
        verify(repository).save(any());
        verify(eventPublisher).publishEvent(new NotificationCreatedEvent(42L, 100L));
    }

    @Test
    void 혜택이_사라지면_발송을_생략한다() {
        final PriceAlertJob job = new PriceAlertJob(1L, LocalDateTime.now(), 42L, 2L, 0);
        assertThat(useCase.finishPriceAlert(job, Optional.empty())).isFalse();
        verify(jobs).complete(job, "SKIPPED");
        verifyNoInteractions(repository, eventPublisher);
    }

    @Test
    void 수신자와_내용을_저장하고_발급된_ID를_반환한다() {
        final var saved = new Notification(42L, "제목", "본문");
        ReflectionTestUtils.setField(saved, "id", 100L);
        when(repository.save(any())).thenReturn(saved);
        assertThat(useCase.execute(new CreateNotificationCommand(42L, "제목", "본문"))).isEqualTo(100L);
        final var captor = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().userId()).isEqualTo(42L);
        assertThat(captor.getValue().title()).isEqualTo("제목");
        assertThat(captor.getValue().body()).isEqualTo("본문");
        verify(eventPublisher).publishEvent(new NotificationCreatedEvent(42L, 100L));
    }

    @Test
    void 저장소_기술_오류는_전파한다() {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("unavailable"));
        assertThatThrownBy(() -> useCase.execute(new CreateNotificationCommand(42L, "제목", "본문")))
            .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
