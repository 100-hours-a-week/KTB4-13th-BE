package com.book.core.book.infrastructure.client;

import com.book.core.book.application.port.NewBookCollectorException;
import com.book.core.book.application.port.NewBookCollectorFailureReason;
import com.book.core.book.application.port.NewBookCollector;
import com.book.core.book.application.result.BookDetail;
import com.book.core.book.application.result.NewBookCandidate;
import com.book.core.book.domain.Isbn13;
import com.book.core.book.infrastructure.observability.NewBookImportMetrics;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

@Slf4j
@Component
@RequiredArgsConstructor
class NewBookCollectorAdapter implements NewBookCollector {
    private static final int PAGE_SIZE = 100;
    private static final String MISSING_ISBN_ERROR_CODE = "isbnMpngErr";
    private static final Set<String> NATIONAL_LIBRARY_KEY_ERROR_CODES = Set.of("010", "011");
    private static final Set<String> JEONGBO_NARU_KEY_ERROR_CODES = Set.of("authErr");
    private final NationalLibraryClient nationalLibrary;
    private final JeongboNaruClient jeongboNaru;
    private final NewBookImportMetrics metrics;

    @Override
    public List<NewBookCandidate> collectCandidates(final LocalDate from, final LocalDate through) {
        final var candidates = new ArrayList<NewBookCandidate>();
        int calls = 0;
        try {
            for (int pageNumber = 1;; pageNumber++) {
                calls = pageNumber;
                final int page = pageNumber;
                final var response = call(() -> nationalLibrary.searchPaperBooks(from, through, page, PAGE_SIZE));
                final int totalCount = totalCount(response, page);
                if (response.docs() != null) {
                    response.docs().stream().map(NewBookCollectorAdapter::toCandidate).filter(Objects::nonNull)
                        .forEachOrdered(candidates::add);
                }
                if ((long) page * PAGE_SIZE >= totalCount) {
                    break;
                }
            }
        } finally {
            final int candidateCount = candidates.size();
            log.atInfo().addKeyValue("listCallCount", calls).addKeyValue("candidateCount", candidateCount)
                .log("[BOOK] 국중도 신간 후보 수집이 종료됐습니다. listCallCount={}, candidateCount={}", calls, candidateCount);
        }
        return List.copyOf(candidates);
    }

    @Override
    public Optional<BookDetail> findDetail(final String isbn13) {
        final var body = call(() -> jeongboNaru.findBookDetail(isbn13)).response();
        if (body == null) {
            throw new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY);
        }
        if (body.error() != null || body.errCode() != null) {
            metrics.recordExternalError("jeongbo_naru", body.errCode());
            if (MISSING_ISBN_ERROR_CODE.equals(body.errCode())) {
                return Optional.empty();
            }
            throw bodyError(JEONGBO_NARU_KEY_ERROR_CODES, body.errCode());
        }
        if (body.detail() == null) {
            return Optional.empty();
        }
        return body.detail().stream().map(JeongboNaruResponse.Detail::book).filter(Objects::nonNull)
            .filter((final var book) -> Isbn13.normalize(book.isbn13()).filter(isbn13::equals).isPresent())
            .map(NewBookCollectorAdapter::toBookDetail).flatMap(Optional::stream).findFirst();
    }

    private int totalCount(final NationalLibraryResponse response, final int pageNumber) {
        if ("ERROR".equals(response.result())) {
            metrics.recordExternalError("national_library", response.errorCode());
            throw bodyError(NATIONAL_LIBRARY_KEY_ERROR_CODES, response.errorCode());
        }
        final int totalCount;
        try {
            totalCount = Integer.parseInt(Objects.requireNonNull(response.totalCount()).strip());
        } catch (final NullPointerException | NumberFormatException exception) {
            throw new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY);
        }
        final boolean noDocs = response.docs() == null || response.docs().isEmpty();
        if (totalCount < 0 || (totalCount > (long) (pageNumber - 1) * PAGE_SIZE && noDocs)) {
            throw new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY);
        }
        return totalCount;
    }

    /** 인증키 오류로 확인된 코드만 요청 거부로 봅니다. 나머지 코드는 다시 시도할 수 있는 오류로 봅니다. */
    private static NewBookCollectorException bodyError(final Set<String> keyErrorCodes, final String errorCode) {
        if (errorCode != null && keyErrorCodes.contains(errorCode)) {
            return new NewBookCollectorException(NewBookCollectorFailureReason.REJECTED, errorCode);
        }
        return new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY, errorCode);
    }

    private static NewBookCandidate toCandidate(final NationalLibraryResponse.Book book) {
        LocalDate publishedAt = date(book.realPublishDate());
        if (publishedAt == null) {
            publishedAt = date(book.publishPredate());
        }
        if (book.isbn13() == null || publishedAt == null) {
            return null;
        }
        return new NewBookCandidate(book.isbn13(), publishedAt);
    }

    private static Optional<BookDetail> toBookDetail(final JeongboNaruResponse.Book book) {
        if (!present(book.bookname()) || !present(book.authors()) || !present(book.publisher()) || !present(book.classNo())) {
            return Optional.empty();
        }
        return Optional.of(new BookDetail(book.bookname().strip(), book.authors().strip(), stripOrNull(book.description()),
            book.publisher().strip(), book.classNo().strip(), stripOrNull(book.bookImageUrl())));
    }

    private static LocalDate date(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip(), DateTimeFormatter.BASIC_ISO_DATE);
        } catch (final DateTimeParseException exception) {
            return null;
        }
    }

    private static boolean present(final String value) {
        return value != null && !value.isBlank();
    }

    private static String stripOrNull(final String value) {
        if (present(value)) {
            return value.strip();
        }
        return null;
    }

    private static <T> T call(final Supplier<T> request) {
        final T response;
        try {
            response = request.get();
        } catch (final RestClientException exception) {
            throw new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY);
        }
        if (response == null) {
            throw new NewBookCollectorException(NewBookCollectorFailureReason.TEMPORARY);
        }
        return response;
    }
}
