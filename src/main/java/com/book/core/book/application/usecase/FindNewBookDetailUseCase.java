package com.book.core.book.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.book.application.port.BookRepositoryPort;
import com.book.core.book.application.port.NewBookCollector;
import com.book.core.book.application.port.NewBookCollectorException;
import com.book.core.book.application.port.NewBookDetailCallBudget;
import com.book.core.book.application.port.NewBookRetryWait;
import com.book.core.book.application.result.NewBookDetailFound;
import com.book.core.book.application.result.NewBookDetailLookup;
import com.book.core.book.application.result.NewBookDetailLookupResult;
import com.book.core.book.application.result.NewBookImportOutcome;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@UseCase
@RequiredArgsConstructor
public class FindNewBookDetailUseCase {
    static final int MAX_ATTEMPTS = 2;
    static final Duration BASE_DELAY = Duration.ofMillis(500);
    static final Duration MAX_DELAY = Duration.ofSeconds(5);
    private final BookRepositoryPort books;
    private final NewBookCollector collector;
    private final NewBookDetailCallBudget budget;
    private final NewBookRetryWait retryWait;

    public NewBookDetailLookupResult findDetail(final String isbn13) {
        if (books.existsByIsbn13(isbn13)) {
            return new NewBookDetailLookupResult(NewBookImportOutcome.ALREADY_REGISTERED, 0);
        }
        for (int attempt = 1;; attempt++) {
            if (!budget.tryAcquire()) {
                return new NewBookDetailLookupResult(NewBookImportOutcome.BUDGET_EXHAUSTED, attempt - 1);
            }
            try {
                return new NewBookDetailLookupResult(lookup(isbn13), attempt);
            } catch (final NewBookCollectorException exception) {
                log.atInfo().addKeyValue("isbn13", isbn13).addKeyValue("attempt", attempt).addKeyValue("reason", exception.reason())
                    .addKeyValue("externalCode", exception.externalCode())
                    .log("[BOOK] 신간 도서 상세 조회에 실패했습니다. isbn13={}, attempt={}, reason={}, externalCode={}", isbn13, attempt,
                        exception.reason(), exception.externalCode());
                switch (exception.reason()) {
                    case REJECTED -> throw new NewBookDetailRejectedException(exception, attempt);
                    case RATE_LIMIT -> {
                        return new NewBookDetailLookupResult(NewBookImportOutcome.RATE_LIMITED, attempt);
                    }
                    case TEMPORARY -> {
                        if (attempt >= MAX_ATTEMPTS) {
                            return new NewBookDetailLookupResult(NewBookImportOutcome.LOOKUP_FAILED, attempt);
                        }
                        retryWait.await(jitteredDelay(attempt));
                    }
                }
            }
        }
    }

    private NewBookDetailLookup lookup(final String isbn13) {
        final var detail = collector.findDetail(isbn13);
        if (detail.isEmpty()) {
            return NewBookImportOutcome.MISSING_DETAIL;
        }
        return new NewBookDetailFound(detail.orElseThrow());
    }

    static Duration jitteredDelay(final int attempt) {
        final long ceilingMs = Math.min(MAX_DELAY.toMillis(), BASE_DELAY.toMillis() << (attempt - 1));
        return Duration.ofMillis(ThreadLocalRandom.current().nextLong(ceilingMs + 1));
    }
}
