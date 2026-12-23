package com.book.core.book.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.book.application.port.NewBookCollectorException;
import com.book.core.book.application.port.NewBookCollectorFailureReason;
import com.book.core.book.application.port.NewBookDetailCallBudget;
import com.book.core.book.application.port.BookRepositoryPort;
import com.book.core.book.application.port.DuplicateImportedIsbnException;
import com.book.core.book.application.port.NewBookCollector;
import com.book.core.book.application.port.NewBookImportCompletion;
import com.book.core.book.application.port.NewBookImportNotifier;
import com.book.core.book.application.port.NewBookRetryWait;
import com.book.core.book.application.result.BookDetail;
import com.book.core.book.application.result.NewBookCandidate;
import com.book.core.book.application.result.NewBookDetailFound;
import com.book.core.book.application.result.NewBookDetailLookupResult;
import com.book.core.book.application.result.NewBookImportOutcome;
import com.book.core.book.application.result.NewBookImportReport;
import com.book.core.book.application.service.NewBookImportService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class NewBookImportUseCasesTest {
    private static final String ISBN = "9788983921987";
    private static final String OTHER_ISBN = "9788972756194";
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 12);
    private static final NewBookCandidate CANDIDATE = new NewBookCandidate(ISBN, TODAY.minusDays(1));
    private static final NewBookCandidate OTHER_CANDIDATE = new NewBookCandidate(OTHER_ISBN, TODAY.minusDays(2));

    @Mock
    private NewBookCollector collector;
    @Mock
    private NewBookImportNotifier notifier;
    @Mock
    private CollectNewBooksUseCase collection;
    @Mock
    private FindNewBookDetailUseCase details;
    @Mock
    private BookRepositoryPort books;
    @Mock
    private NewBookDetailCallBudget budget;
    @Mock
    private RegisterNewBookUseCase registration;
    @Mock
    private NewBookRetryWait retryWait;
    @Mock
    private NewBookImportCompletion completion;
    private Clock clock = Clock.systemUTC();

    @Test
    void 최근_30일_후보의_ISBN을_정규화하고_중복은_처음_출간일을_유지한다() {
        when(collector.collectCandidates(TODAY.minusDays(30), TODAY.minusDays(1))).thenReturn(
            List.of(new NewBookCandidate("978-89-8392-198-7", TODAY.minusDays(1)), new NewBookCandidate("9788983921988", TODAY),
                new NewBookCandidate(ISBN, TODAY.minusDays(9)), OTHER_CANDIDATE));

        assertThat(new CollectNewBooksUseCase(collector).collect(TODAY)).containsExactly(CANDIDATE, OTHER_CANDIDATE);
    }

    @Test
    void 호출_제한을_만나면_남은_ISBN을_조회하지_않고_다시_시도할_수_있게_남긴다() {
        when(collection.collect(TODAY)).thenReturn(List.of(CANDIDATE, OTHER_CANDIDATE));
        when(details.findDetail(ISBN)).thenReturn(new NewBookDetailLookupResult(NewBookImportOutcome.RATE_LIMITED, 1));

        service().importNewBooks(TODAY);

        verify(details).findDetail(ISBN);
        verifyNoMoreInteractions(details);
        verify(completion, never()).complete(any());
        verify(notifier).send(argThat(NewBookImportReport::failed));
    }

    @Test
    void 오늘_배치가_끝났으면_수집과_알림_없이_건너뛴다() {
        when(completion.isCompleted(TODAY)).thenReturn(true);

        service().importNewBooks(TODAY);

        verifyNoInteractions(collection, details, notifier);
        verify(completion, never()).complete(any());
    }

    @ParameterizedTest
    @EnumSource(value = NewBookImportOutcome.class, names = {"MISSING_DETAIL", "BUDGET_EXHAUSTED"})
    void 정상_종료와_호출_한도_소진은_오늘_배치를_끝낸다(final NewBookImportOutcome outcome) {
        runBatchWith(outcome, 1);

        verify(completion).complete(TODAY);
    }

    @Test
    void 요청_거부는_다시_시도해도_같으므로_오늘_배치를_끝낸다() {
        when(collection.collect(TODAY)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED, "011"));

        assertThatThrownBy(() -> service().importNewBooks(TODAY)).isInstanceOf(NewBookCollectorException.class);

        verify(completion).complete(TODAY);
    }

    @Test
    void 요청_거부의_완료_기록이_실패해도_원래_예외를_던진다() {
        final NewBookCollectorException rejected = new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED, "011");
        final DataAccessResourceFailureException completionFailure = new DataAccessResourceFailureException("db down");
        when(collection.collect(TODAY)).thenThrow(rejected);
        doThrow(completionFailure).when(completion).complete(TODAY);

        assertThatThrownBy(() -> service().importNewBooks(TODAY)).isSameAs(rejected).hasSuppressedException(completionFailure);
    }

    @Test
    void 일시_오류로_실패하면_같은_날_다시_시도할_수_있게_남긴다() {
        when(collection.collect(TODAY)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY));

        assertThatThrownBy(() -> service().importNewBooks(TODAY)).isInstanceOf(NewBookCollectorException.class);

        verify(completion, never()).complete(any());
    }

    @Test
    void 실행_시간_상한을_넘으면_남은_후보를_조회하지_않고_다시_시도할_수_있게_남긴다() {
        final Instant start = Instant.parse("2026-11-12T18:00:00Z");
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(start, start, start.plus(Duration.ofHours(3)));

        runBatchWith(NewBookImportOutcome.MISSING_DETAIL, 3);

        verify(details, times(1)).findDetail(any());
        verify(completion, never()).complete(any());
        verify(notifier).send(argThat((final NewBookImportReport report) -> report.failureReason().contains("상한 180분")));
    }

    @Test
    void 이미_등록된_도서는_호출하지_않는다() {
        when(books.existsByIsbn13(ISBN)).thenReturn(true);

        assertThat(importer().findDetail(ISBN).lookup()).isEqualTo(NewBookImportOutcome.ALREADY_REGISTERED);
        verifyNoInteractions(budget, collector, registration);
    }

    @Test
    void 예산이_없으면_상세_조회하지_않는다() {
        assertThat(importer().findDetail(ISBN).lookup()).isEqualTo(NewBookImportOutcome.BUDGET_EXHAUSTED);
        verifyNoInteractions(collector, registration);
    }

    @Test
    void 상세가_없으면_저장하지_않는다() {
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenReturn(Optional.empty());

        assertThat(importer().findDetail(ISBN).lookup()).isEqualTo(NewBookImportOutcome.MISSING_DETAIL);
        verifyNoInteractions(registration);
    }

    @Test
    void 정보나루_호출_제한이면_RATE_LIMITED로_멈춘다() {
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.RATE_LIMIT));

        assertThat(importer().findDetail(ISBN).lookup()).isEqualTo(NewBookImportOutcome.RATE_LIMITED);
        verifyNoInteractions(registration);
    }

    @Test
    void 일시_오류가_두_번_이어지면_예산을_시도마다_쓰고_LOOKUP_FAILED로_집계한다() {
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY));

        final var result = importer().findDetail(ISBN);

        assertThat(result).isEqualTo(new NewBookDetailLookupResult(NewBookImportOutcome.LOOKUP_FAILED, 2));
        verify(budget, times(2)).tryAcquire();
        verify(collector, times(2)).findDetail(ISBN);
        verify(retryWait).await(argThat((final Duration delay) -> !delay.isNegative() && delay.toMillis() <= 500));
    }

    @Test
    void 일시_오류_뒤_재시도에_성공하면_호출_두_번으로_집계한다() {
        final var detail = new BookDetail("신간", "저자", null, "출판사", "800", null);
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY))
            .thenReturn(Optional.of(detail));

        assertThat(importer().findDetail(ISBN)).isEqualTo(new NewBookDetailLookupResult(new NewBookDetailFound(detail), 2));
    }

    @Test
    void 재시도_전에_예산이_떨어지면_다시_호출하지_않고_BUDGET_EXHAUSTED로_멈춘다() {
        when(budget.tryAcquire()).thenReturn(true, false);
        when(collector.findDetail(ISBN)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY));

        assertThat(importer().findDetail(ISBN)).isEqualTo(new NewBookDetailLookupResult(NewBookImportOutcome.BUDGET_EXHAUSTED, 1));
        verify(collector, times(1)).findDetail(ISBN);
    }

    @Test
    void 요청_거부와_호출_제한은_다시_시도하지_않는다() {
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.RATE_LIMIT),
            new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED, "authErr"));

        assertThat(importer().findDetail(ISBN)).isEqualTo(new NewBookDetailLookupResult(NewBookImportOutcome.RATE_LIMITED, 1));
        assertThatThrownBy(() -> importer().findDetail(ISBN)).isInstanceOf(NewBookDetailRejectedException.class);
        verify(collector, times(2)).findDetail(ISBN);
        verifyNoInteractions(retryWait);
    }

    @Test
    void 재시도_대기는_지수로_늘어난_상한_안에서_무작위로_정한다() {
        for (int i = 0; i < 100; i++) {
            assertThat(FindNewBookDetailUseCase.jitteredDelay(1)).isBetween(Duration.ZERO, Duration.ofMillis(500));
            assertThat(FindNewBookDetailUseCase.jitteredDelay(2)).isBetween(Duration.ZERO, Duration.ofSeconds(1));
            assertThat(FindNewBookDetailUseCase.jitteredDelay(10)).isBetween(Duration.ZERO, Duration.ofSeconds(5));
        }
    }

    @Test
    void 요청_거부는_원래_예외와_호출_수를_담아_던진다() {
        final var rejected = new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED);
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenThrow(rejected);

        assertThatThrownBy(() -> importer().findDetail(ISBN)).isInstanceOfSatisfying(NewBookDetailRejectedException.class,
            (final var exception) -> {
                assertThat(exception.getCause()).isSameAs(rejected);
                assertThat(exception.callCount()).isEqualTo(1);
            });
    }

    @Test
    void 일시_오류_뒤_재시도에서_요청_거부가_나면_호출_두_번으로_던진다() {
        when(budget.tryAcquire()).thenReturn(true);
        when(collector.findDetail(ISBN)).thenThrow(new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY),
            new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED));

        assertThatThrownBy(() -> importer().findDetail(ISBN)).isInstanceOfSatisfying(NewBookDetailRejectedException.class,
            (final var exception) -> assertThat(exception.callCount()).isEqualTo(2));
        verify(budget, times(2)).tryAcquire();
    }

    @Test
    void 요청_거부가_나면_남은_후보를_조회하지_않고_실패로_보고한다() {
        when(collection.collect(TODAY)).thenReturn(List.of(CANDIDATE, OTHER_CANDIDATE));
        final var rejected = new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED, "authErr");
        when(details.findDetail(ISBN)).thenThrow(new NewBookDetailRejectedException(rejected, 2));

        assertThatThrownBy(() -> service().importNewBooks(TODAY))
            .isSameAs(rejected);
        verify(details).findDetail(ISBN);
        verifyNoMoreInteractions(details);
        verify(notifier).send(argThat((final var report) -> report.failureReason().contains("authErr") && report.detailCallCount() == 2));
    }

    @Test
    void 일시_오류가_연속_5회면_중단한다() {
        runBatchWith(NewBookImportOutcome.LOOKUP_FAILED, 7);

        verify(details, times(5)).findDetail(any());
        verify(completion, never()).complete(any());
        verify(notifier).send(argThat(NewBookImportReport::failed));
    }

    @Test
    void 조회_후_등록하고_ISBN_중복과_다른_저장_제약을_구분한다() {
        final var detail = new BookDetail("신간", "저자", null, "출판사", "800", null);
        when(collection.collect(TODAY)).thenReturn(List.of(CANDIDATE, OTHER_CANDIDATE));
        when(details.findDetail(any())).thenReturn(new NewBookDetailLookupResult(new NewBookDetailFound(detail), 1));
        when(registration.register(CANDIDATE, detail)).thenThrow(new DuplicateImportedIsbnException(new RuntimeException()));
        when(registration.register(OTHER_CANDIDATE, detail)).thenThrow(new DataIntegrityViolationException("other constraint"));
        final var logger = (Logger) LoggerFactory.getLogger(NewBookImportService.class);
        final var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            service().importNewBooks(TODAY);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        final var order = inOrder(details, registration);
        order.verify(details).findDetail(ISBN);
        order.verify(registration).register(CANDIDATE, detail);
        order.verify(details).findDetail(OTHER_ISBN);
        order.verify(registration).register(OTHER_CANDIDATE, detail);
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).anySatisfy(
            (final var message) -> assertThat(message).contains("outcomes={ALREADY_REGISTERED_AFTER_LOOKUP=1, STORAGE_REJECTED=1}"));
    }

    @Test
    void 도서_규칙을_어긴_상세는_저장_제약_위반으로_세고_다음_후보를_계속_처리한다() {
        final var detail = new BookDetail("신간", "저자", null, "출판사", "800", null);
        when(collection.collect(TODAY)).thenReturn(List.of(CANDIDATE, OTHER_CANDIDATE));
        when(details.findDetail(any())).thenReturn(new NewBookDetailLookupResult(new NewBookDetailFound(detail), 1));
        when(registration.register(CANDIDATE, detail)).thenThrow(new CoreException(ErrorCode.INVALID_REQUEST));
        when(registration.register(OTHER_CANDIDATE, detail)).thenReturn(true);

        service().importNewBooks(TODAY);

        verify(notifier).send(argThat((final var report) -> report.outcomes()
            .equals(Map.of(NewBookImportOutcome.STORAGE_REJECTED, 1, NewBookImportOutcome.REGISTERED, 1))));
    }

    private void runBatchWith(final NewBookImportOutcome outcome, final int candidates) {
        final var isbns = IntStream.range(0, candidates)
            .mapToObj((final var index) -> index == 0 ? ISBN : "97889839219" + String.format("%02d", index))
            .map((final var isbn) -> new NewBookCandidate(isbn, TODAY.minusDays(1))).toList();
        when(collection.collect(TODAY)).thenReturn(isbns);
        when(details.findDetail(any())).thenReturn(new NewBookDetailLookupResult(outcome, 1));

        service().importNewBooks(TODAY);
    }

    private NewBookImportService service() {
        return new NewBookImportService(collection, details, registration, notifier, completion, clock);
    }

    private FindNewBookDetailUseCase importer() {
        return new FindNewBookDetailUseCase(books, collector, budget, retryWait);
    }
}
