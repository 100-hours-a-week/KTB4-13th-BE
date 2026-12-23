package com.book.core.book.application.service;

import com.book.common.exception.CoreException;
import com.book.core.book.application.port.NewBookCollectorException;
import com.book.core.book.application.port.DuplicateImportedIsbnException;
import com.book.core.book.application.port.NewBookCollectorFailureReason;
import com.book.core.book.application.port.NewBookImportCompletion;
import com.book.core.book.application.port.NewBookImportNotifier;
import com.book.core.book.application.result.NewBookCandidate;
import com.book.core.book.application.result.NewBookDetailFound;
import com.book.core.book.application.result.NewBookDetailLookupResult;
import com.book.core.book.application.result.NewBookImportOutcome;
import com.book.core.book.application.result.NewBookImportReport;
import com.book.core.book.application.usecase.CollectNewBooksUseCase;
import com.book.core.book.application.usecase.FindNewBookDetailUseCase;
import com.book.core.book.application.usecase.NewBookDetailRejectedException;
import com.book.core.book.application.usecase.RegisterNewBookUseCase;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class NewBookImportService {
    private static final int MAX_CONSECUTIVE_LOOKUP_FAILURES = 5;
    static final Duration MAX_RUN_TIME = Duration.ofHours(3);
    private final CollectNewBooksUseCase collectCandidates;
    private final FindNewBookDetailUseCase findNewBookDetail;
    private final RegisterNewBookUseCase registerNewBook;

    private final NewBookImportNotifier notifier;
    private final NewBookImportCompletion completion;
    private final Clock clock;

    public void importNewBooks(final LocalDate today) {
        if (completion.isCompleted(today)) {
            log.atInfo().addKeyValue("date", today).log("[BOOK] 오늘 신간 도서 등록 배치가 이미 끝나 건너뜁니다. date={}", today);
            return;
        }
        final var run = new NewBookImportRun();
        final String previousRunId = MDC.get("runId");
        try {
            importCandidates(today, run);
            if (run.failureReason == null) {
                completion.complete(today);
            }
        } catch (final RuntimeException exception) {
            if (exception instanceof NewBookCollectorException collectorException) {
                run.failureReason = collectorException.summary();
                // 인증키 오류는 다시 시도해도 결과가 같으므로 그날 배치를 끝냅니다.
                if (collectorException.reason() == NewBookCollectorFailureReason.REJECTED) {
                    try {
                        completion.complete(today);
                    } catch (final RuntimeException completionFailure) {
                        collectorException.addSuppressed(completionFailure);
                    }
                }
            } else {
                run.failureReason = exception.getClass().getSimpleName();
            }
            throw exception;
        } finally {
            try {
                if (run.runId != null) {
                    report(run);
                }
            } finally {
                if (previousRunId == null) {
                    MDC.remove("runId");
                } else {
                    MDC.put("runId", previousRunId);
                }
            }
        }
    }

    private void importCandidates(final LocalDate today, final NewBookImportRun run) {
        final long startedAt = System.nanoTime();
        final Instant deadline = clock.instant().plus(MAX_RUN_TIME);
        run.runId = UUID.randomUUID();
        MDC.put("runId", run.runId.toString());
        try {
            log.info("[BOOK] 신간 도서 등록 배치를 시작합니다. runId={}", run.runId);
            final var candidates = collectCandidates.collect(today);
            run.candidateCount = candidates.size();
            int consecutiveFailures = 0;
            for (final NewBookCandidate candidate : candidates) {
                if (!clock.instant().isBefore(deadline)) {
                    run.failureReason = "실행 시간이 상한 %d분을 넘어 중단했습니다.".formatted(MAX_RUN_TIME.toMinutes());
                    break;
                }
                final NewBookImportOutcome outcome = importBook(candidate, run);
                run.outcomes.merge(outcome, 1, Integer::sum);
                if (outcome == NewBookImportOutcome.BUDGET_EXHAUSTED) {
                    break;
                }
                if (outcome == NewBookImportOutcome.RATE_LIMITED) {
                    run.failureReason = outcome.description();
                    break;
                }
                if (outcome == NewBookImportOutcome.LOOKUP_FAILED) {
                    consecutiveFailures++;
                } else if (outcome != NewBookImportOutcome.ALREADY_REGISTERED) {
                    consecutiveFailures = 0;
                }
                if (consecutiveFailures >= MAX_CONSECUTIVE_LOOKUP_FAILURES) {
                    run.failureReason = "외부 API 상세 조회가 연속 %d회 실패해 중단했습니다.".formatted(consecutiveFailures);
                    break;
                }
            }
        } finally {
            run.elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;
        }
    }

    private void report(final NewBookImportRun run) {
        final var report =
            new NewBookImportReport(run.runId, run.elapsedMs, run.candidateCount, run.detailCallCount, run.outcomes, run.failureReason);
        var event = log.atInfo();
        if (report.failed()) {
            event = log.atError().addKeyValue("reason", report.failureReason());
        }
        event.addKeyValue("candidateCount", report.candidateCount()).addKeyValue("detailCallCount", report.detailCallCount())
            .addKeyValue("outcomes", report.outcomes()).addKeyValue("elapsedMs", report.elapsedMs())
            .log("[BOOK] 신간 도서 등록 배치가 {}. runId={}, candidateCount={}, detailCallCount={}, outcomes={}, elapsedMs={}, reason={}",
                report.status(), report.runId(), report.candidateCount(), report.detailCallCount(), report.outcomes(), report.elapsedMs(),
                report.failureReason());
        try {
            notifier.send(report);
        } catch (final RuntimeException exception) {
            log.atWarn().addKeyValue("reason", exception.getClass().getSimpleName()).log("[BOOK] 신간 도서 등록 배치 디스코드 알림 전송에 실패했습니다. runId={}",
                report.runId());
        }
    }

    private NewBookImportOutcome importBook(final NewBookCandidate candidate, final NewBookImportRun run) {
        final String isbn13 = candidate.isbn13();
        final long startedAt = System.nanoTime();
        final NewBookDetailLookupResult result;
        try {
            result = findNewBookDetail.findDetail(isbn13);
        } catch (final NewBookDetailRejectedException exception) {
            run.detailCallCount += exception.callCount();
            throw exception.getCause();
        }
        run.detailCallCount += result.callCount();
        return switch (result.lookup()) {
            case NewBookImportOutcome outcome -> {
                if (result.callCount() > 0) {
                    logDetailElapsed(isbn13, startedAt);
                }
                yield outcome;
            }
            case NewBookDetailFound found -> registerBook(candidate, found, startedAt);
        };
    }

    private NewBookImportOutcome registerBook(final NewBookCandidate candidate, final NewBookDetailFound found, final long startedAt) {
        final String isbn13 = candidate.isbn13();
        try {
            if (registerNewBook.register(candidate, found.detail())) {
                return NewBookImportOutcome.REGISTERED;
            }
            return NewBookImportOutcome.ALREADY_REGISTERED_AFTER_LOOKUP;
        } catch (final DuplicateImportedIsbnException exception) {
            return NewBookImportOutcome.ALREADY_REGISTERED_AFTER_LOOKUP;
        } catch (final CoreException | DataIntegrityViolationException exception) {
            log.atWarn().addKeyValue("isbn13", isbn13).log("[BOOK] 신간 도서 저장 제약을 충족하지 못했습니다. isbn13={}", isbn13);
            return NewBookImportOutcome.STORAGE_REJECTED;
        } finally {
            logDetailElapsed(isbn13, startedAt);
        }
    }

    private void logDetailElapsed(final String isbn13, final long startedAt) {
        final long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;
        log.atDebug().addKeyValue("isbn13", isbn13).addKeyValue("elapsedMs", elapsedMs)
            .log("[BOOK] 신간 도서 상세 처리가 종료됐습니다. isbn13={}, elapsedMs={}", isbn13, elapsedMs);
    }
}
