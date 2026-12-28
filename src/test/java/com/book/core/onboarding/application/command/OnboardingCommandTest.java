package com.book.core.onboarding.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class OnboardingCommandTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidIds")
    void 잘못된_ID는_목록_검증보다_먼저_거부한다(final String scenario, final ThrowingCallable createCommand) {
        assertThatThrownBy(createCommand).isInstanceOf(CoreException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSelections")
    void null_목록과_항목은_기존_선택_오류로_거부한다(
        final String scenario,
        final ThrowingCallable createCommand,
        final ErrorCode expectedError
    ) {
        assertThatThrownBy(createCommand).isInstanceOf(CoreException.class).extracting("errorCode").isEqualTo(expectedError);
    }

    @ParameterizedTest
    @MethodSource("selections")
    void 답변_선택은_값과_순서를_보존하고_변경할_수_없는_복사본으로_저장한다(final List<Long> selection) {
        final List<Long> input = new ArrayList<>(selection);
        final PutOnboardingAnswersCommand command = new PutOnboardingAnswersCommand(42L, 1L, input);

        input.clear();

        assertThat(command.optionIds()).containsExactlyElementsOf(selection);
        assertThatThrownBy(() -> command.optionIds().add(2L)).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @MethodSource("selections")
    void 도서_선택은_값과_순서를_보존하고_변경할_수_없는_복사본으로_저장한다(final List<Long> selection) {
        final List<Long> input = new ArrayList<>(selection);
        final PutOnboardingBooksCommand command = new PutOnboardingBooksCommand(42L, input);

        input.clear();

        assertThat(command.bookIds()).containsExactlyElementsOf(selection);
        assertThatThrownBy(() -> command.bookIds().add(2L)).isInstanceOf(UnsupportedOperationException.class);
    }

    private static Stream<Arguments> invalidIds() {
        return Stream.<Long>of(null, 0L, -1L).flatMap((final Long invalidId) -> Stream.of(
            arguments("답변 사용자 ID: " + invalidId,
                (ThrowingCallable) () -> new PutOnboardingAnswersCommand(invalidId, 1L, null)),
            arguments("답변 질문 ID: " + invalidId,
                (ThrowingCallable) () -> new PutOnboardingAnswersCommand(42L, invalidId, null)),
            arguments("도서 사용자 ID: " + invalidId,
                (ThrowingCallable) () -> new PutOnboardingBooksCommand(invalidId, null)),
            arguments("진행 조회 사용자 ID: " + invalidId,
                (ThrowingCallable) () -> new GetOnboardingProgressCommand(invalidId)),
            arguments("개인화 동의 사용자 ID: " + invalidId,
                (ThrowingCallable) () -> new RecordPersonalizationAgreementCommand(invalidId))));
    }

    private static Stream<Arguments> invalidSelections() {
        return Stream.of(
            arguments("답변 목록 null", (ThrowingCallable) () -> new PutOnboardingAnswersCommand(42L, 1L, null),
                ErrorCode.INVALID_ONBOARDING_ANSWER_SELECTION),
            arguments("답변 항목 null", (ThrowingCallable) () -> new PutOnboardingAnswersCommand(42L, 1L, Arrays.asList(1L, null)),
                ErrorCode.INVALID_ONBOARDING_ANSWER_SELECTION),
            arguments("도서 목록 null", (ThrowingCallable) () -> new PutOnboardingBooksCommand(42L, null),
                ErrorCode.INVALID_ONBOARDING_BOOK_SELECTION),
            arguments("도서 항목 null", (ThrowingCallable) () -> new PutOnboardingBooksCommand(42L, Arrays.asList(1L, null)),
                ErrorCode.INVALID_ONBOARDING_BOOK_SELECTION));
    }

    private static Stream<List<Long>> selections() {
        return Stream.of(List.of(3L, 1L), List.of(0L, -1L));
    }
}
