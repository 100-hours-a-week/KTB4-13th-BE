package com.book.core.preference.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.memory.application.command.ExtractUserMemoriesCommand;
import com.book.core.agentchat.application.result.MemoryExtractionTarget;
import com.book.core.agentchat.application.usecase.GetChatHistoryUseCase;
import com.book.core.agentchat.application.usecase.GetMemoryExtractionTargetsUseCase;
import com.book.core.memory.application.command.DeleteUserMemoriesCommand;
import com.book.core.memory.application.command.SaveUserMemoriesCommand;
import com.book.core.memory.application.result.UserMemoryGroupResult;
import com.book.core.memory.application.usecase.DeleteAllUserMemoriesUseCase;
import com.book.core.memory.application.usecase.DeleteUserMemoriesUseCase;
import com.book.core.memory.application.usecase.ExtractUserMemoriesUseCase;
import com.book.core.memory.application.usecase.GetUserMemoriesUseCase;
import com.book.core.memory.application.usecase.SaveUserMemoriesUseCase;
import com.book.core.memory.domain.UserMemoryType;
import com.book.core.onboarding.application.command.GetOnboardingProgressCommand;
import com.book.core.onboarding.application.result.OnboardingAnswerGroupResult;
import com.book.core.onboarding.application.result.OnboardingOptionResult;
import com.book.core.onboarding.application.result.OnboardingProgressResult;
import com.book.core.onboarding.application.usecase.CheckPersonalizationAgreementUseCase;
import com.book.core.onboarding.application.usecase.GetOnboardingProgressUseCase;
import com.book.core.onboarding.application.usecase.GetProfileRefreshTargetsUseCase;
import com.book.core.onboarding.application.usecase.PersonalizationProfileUseCase;
import com.book.core.onboarding.domain.OnboardingStatus;
import com.book.core.recommendation.application.usecase.RefreshRecommendationFeedUseCase;
import com.book.core.user.application.usecase.CheckUserRestrictionUseCase;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.test.util.ReflectionTestUtils;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.invocation.InvocationOnMock;

class UserPreferenceServiceTest {
    private static final Long USER_ID = 42L;

    private final GetOnboardingProgressUseCase getOnboardingProgressUseCase = mock(GetOnboardingProgressUseCase.class);
    private final GetUserMemoriesUseCase getUserMemoriesUseCase = mock(GetUserMemoriesUseCase.class);
    private final DeleteUserMemoriesUseCase deleteUserMemoriesUseCase = mock(DeleteUserMemoriesUseCase.class);
    private final DeleteAllUserMemoriesUseCase deleteAllUserMemoriesUseCase = mock(DeleteAllUserMemoriesUseCase.class);
    private final GetMemoryExtractionTargetsUseCase getMemoryExtractionTargetsUseCase = mock(GetMemoryExtractionTargetsUseCase.class);
    private final RefreshRecommendationFeedUseCase refreshRecommendationFeedUseCase = mock(RefreshRecommendationFeedUseCase.class);
    private final PersonalizationProfileUseCase personalizationProfileUseCase = mock(PersonalizationProfileUseCase.class);
    private final GetProfileRefreshTargetsUseCase getProfileRefreshTargetsUseCase = mock(GetProfileRefreshTargetsUseCase.class);
    private final GetChatHistoryUseCase getChatHistoryUseCase = mock(GetChatHistoryUseCase.class);
    private final CheckPersonalizationAgreementUseCase agreement = mock(CheckPersonalizationAgreementUseCase.class);
    private final ExtractUserMemoriesUseCase extraction = mock(ExtractUserMemoriesUseCase.class);
    private final SaveUserMemoriesUseCase save = mock(SaveUserMemoriesUseCase.class);
    private final CheckUserRestrictionUseCase checkUserRestrictionUseCase = mock(CheckUserRestrictionUseCase.class);
    private final UserPreferenceService userPreferenceService =
        new UserPreferenceService(getOnboardingProgressUseCase, getUserMemoriesUseCase, deleteUserMemoriesUseCase,
            deleteAllUserMemoriesUseCase, agreement, extraction, save, getChatHistoryUseCase, getMemoryExtractionTargetsUseCase,
            personalizationProfileUseCase, getProfileRefreshTargetsUseCase, refreshRecommendationFeedUseCase, checkUserRestrictionUseCase);

    @Test
    void 온보딩을_완료하지_않았으면_조회를_진행하지_않고_409를_던진다() {
        when(getOnboardingProgressUseCase.executeCompleted(new GetOnboardingProgressCommand(USER_ID)))
            .thenThrow(new CoreException(ErrorCode.ONBOARDING_NOT_COMPLETED));

        assertNotCompleted(() -> userPreferenceService.getPreferences(USER_ID));

        verifyNoInteractions(getUserMemoriesUseCase, deleteUserMemoriesUseCase, deleteAllUserMemoriesUseCase);
    }

    @Test
    void 온보딩을_완료하지_않았으면_선택_삭제를_진행하지_않고_409를_던진다() {
        when(getOnboardingProgressUseCase.executeCompleted(new GetOnboardingProgressCommand(USER_ID)))
            .thenThrow(new CoreException(ErrorCode.ONBOARDING_NOT_COMPLETED));

        assertNotCompleted(() -> userPreferenceService.deleteMemories(new DeleteUserMemoriesCommand(USER_ID, List.of(101L))));

        verifyNoInteractions(getUserMemoriesUseCase, deleteUserMemoriesUseCase, deleteAllUserMemoriesUseCase);
    }

    @Test
    void 온보딩을_완료하지_않았으면_전체_삭제를_진행하지_않고_409를_던진다() {
        when(getOnboardingProgressUseCase.executeCompleted(new GetOnboardingProgressCommand(USER_ID)))
            .thenThrow(new CoreException(ErrorCode.ONBOARDING_NOT_COMPLETED));

        assertNotCompleted(() -> userPreferenceService.deleteAllMemories(USER_ID));

        verifyNoInteractions(getUserMemoriesUseCase, deleteUserMemoriesUseCase, deleteAllUserMemoriesUseCase);
    }

    @Test
    void 선택_삭제가_성공하면_요청을_전달하고_프로필을_갱신한다() {
        final DeleteUserMemoriesCommand command = new DeleteUserMemoriesCommand(USER_ID, List.of(101L));
        prepareCompletedOnboarding();
        when(deleteUserMemoriesUseCase.execute(command)).thenReturn(1);

        userPreferenceService.deleteMemories(command);

        verify(deleteUserMemoriesUseCase).execute(command);
        verify(personalizationProfileUseCase).executeUpdate(USER_ID);
    }

    @Test
    void 선택_삭제가_0건이면_프로필을_갱신하지_않는다() {
        final DeleteUserMemoriesCommand command = new DeleteUserMemoriesCommand(USER_ID, List.of(101L));
        prepareCompletedOnboarding();
        when(deleteUserMemoriesUseCase.execute(command)).thenReturn(0);

        userPreferenceService.deleteMemories(command);

        verify(deleteUserMemoriesUseCase).execute(command);
        verifyNoInteractions(personalizationProfileUseCase);
    }

    @Test
    void 선택_삭제_후_프로필_갱신_실패는_삭제_결과에_전파하지_않는다() {
        final DeleteUserMemoriesCommand command = new DeleteUserMemoriesCommand(USER_ID, List.of(101L));
        prepareCompletedOnboarding();
        when(deleteUserMemoriesUseCase.execute(command)).thenReturn(1);
        doThrow(new CoreException(ErrorCode.AI_SERVICE_FAILURE)).when(personalizationProfileUseCase).executeUpdate(USER_ID);

        assertThatCode(() -> userPreferenceService.deleteMemories(command)).doesNotThrowAnyException();

        verify(deleteUserMemoriesUseCase).execute(command);
        verify(personalizationProfileUseCase).executeUpdate(USER_ID);
    }

    @Test
    void 전체_삭제가_성공하면_요청을_전달하고_프로필을_갱신한다() {
        prepareCompletedOnboarding();
        when(deleteAllUserMemoriesUseCase.execute(USER_ID)).thenReturn(1);

        userPreferenceService.deleteAllMemories(USER_ID);

        verify(deleteAllUserMemoriesUseCase).execute(USER_ID);
        verify(personalizationProfileUseCase).executeUpdate(USER_ID);
    }

    @Test
    void 전체_삭제가_0건이면_프로필을_갱신하지_않는다() {
        prepareCompletedOnboarding();
        when(deleteAllUserMemoriesUseCase.execute(USER_ID)).thenReturn(0);

        userPreferenceService.deleteAllMemories(USER_ID);

        verify(deleteAllUserMemoriesUseCase).execute(USER_ID);
        verifyNoInteractions(personalizationProfileUseCase);
    }

    @Test
    void 전체_삭제_후_프로필_갱신_실패는_삭제_결과에_전파하지_않는다() {
        prepareCompletedOnboarding();
        when(deleteAllUserMemoriesUseCase.execute(USER_ID)).thenReturn(1);
        doThrow(new CoreException(ErrorCode.AI_SERVICE_FAILURE)).when(personalizationProfileUseCase).executeUpdate(USER_ID);

        assertThatCode(() -> userPreferenceService.deleteAllMemories(USER_ID)).doesNotThrowAnyException();

        verify(deleteAllUserMemoriesUseCase).execute(USER_ID);
        verify(personalizationProfileUseCase).executeUpdate(USER_ID);
    }

    @Test
    void 야간_프로필_갱신은_기억과_이력이_바뀐_회원을_중복_없이_한_명씩_갱신하고_실패해도_다음_회원을_계속_갱신한다() {
        when(getProfileRefreshTargetsUseCase.execute()).thenReturn(List.of(7L, 3L));
        doThrow(new CoreException(ErrorCode.AI_SERVICE_FAILURE)).when(personalizationProfileUseCase).executeUpdate(3L);

        userPreferenceService.refreshNightlyProfiles(Set.of(7L, 5L));

        final InOrder order = inOrder(personalizationProfileUseCase);
        order.verify(personalizationProfileUseCase).executeUpdate(3L);
        order.verify(personalizationProfileUseCase).executeUpdate(5L);
        order.verify(personalizationProfileUseCase).executeUpdate(7L);
        verify(personalizationProfileUseCase, times(3)).executeUpdate(any());
    }

    @Test
    void 야간_배치는_탈퇴를_신청했거나_최종_탈퇴한_회원의_취향_기억을_추출하지_않고_프로필도_갱신하지_않는다() {
        when(getMemoryExtractionTargetsUseCase.execute()).thenReturn(List.of(new MemoryExtractionTarget(3L, 10L, 2L)));
        when(getChatHistoryUseCase.executeForMemoryExtraction(anyList(), anyInt())).thenReturn(Map.of(10L, List.of()));
        when(checkUserRestrictionUseCase.execute(3L)).thenReturn(true);
        when(agreement.execute(3L)).thenReturn(true);

        assertThat(userPreferenceService.extractNightlyMemories()).isEmpty();
        userPreferenceService.refreshNightlyProfiles(Set.of(3L, 5L));

        verifyNoInteractions(extraction);
        verify(personalizationProfileUseCase).executeUpdate(5L);
        verify(personalizationProfileUseCase, times(1)).executeUpdate(any());
    }

    @Test
    void 야간_배치는_기억_추출_프로필_갱신_추천_재생성_순으로_실행하고_갱신_대상이_없어도_추천을_다시_뽑는다() {
        when(getMemoryExtractionTargetsUseCase.execute()).thenReturn(List.of());
        when(getProfileRefreshTargetsUseCase.execute()).thenReturn(List.of());
        doThrow(new CoreException(ErrorCode.AI_FEED_FAILURE)).when(refreshRecommendationFeedUseCase).execute();

        userPreferenceService.runNightlyBatch();

        final InOrder order = inOrder(getMemoryExtractionTargetsUseCase, getProfileRefreshTargetsUseCase, refreshRecommendationFeedUseCase);
        order.verify(getMemoryExtractionTargetsUseCase).execute();
        order.verify(getProfileRefreshTargetsUseCase).execute();
        order.verify(refreshRecommendationFeedUseCase).execute();
        verifyNoInteractions(personalizationProfileUseCase);
    }

    @Test
    void 완료한_온보딩_답변과_취향_기억을_함께_반환한다() {
        final var answers = List.of(new OnboardingAnswerGroupResult(3L, List.of(new OnboardingOptionResult(9L, null, "economy", "경제경영"))));
        final var memories = List.of(new UserMemoryGroupResult(List.of(102L, 101L), UserMemoryType.TOPIC, "경제 책을 좋아해요", List.of("경제경영"),
            List.of(LocalDate.of(2026, 10, 16))));
        when(getOnboardingProgressUseCase.executeCompleted(new GetOnboardingProgressCommand(USER_ID)))
            .thenReturn(new OnboardingProgressResult(OnboardingStatus.COMPLETED, null, answers, List.of()));
        when(getUserMemoriesUseCase.execute(USER_ID)).thenReturn(memories);

        final var result = userPreferenceService.getPreferences(USER_ID);

        assertThat(result.onboarding()).isEqualTo(answers);
        assertThat(result.memories()).isEqualTo(memories);
    }

    @Test
    void 추출_대상을_세션_100개나_보낼_메시지_1000개_단위로_순서대로_묶어_최근_40개씩_대화를_조회한다() {
        final List<MemoryExtractionTarget> longSessions =
            LongStream.rangeClosed(1, 26).mapToObj((final long id) -> new MemoryExtractionTarget(id, id, 500)).toList();
        final List<MemoryExtractionTarget> shortSessions =
            LongStream.rangeClosed(27, 127).mapToObj((final long id) -> new MemoryExtractionTarget(id, id, 2)).toList();
        final List<MemoryExtractionTarget> targets = new ArrayList<>(longSessions);
        targets.addAll(shortSessions);
        when(getMemoryExtractionTargetsUseCase.execute()).thenReturn(targets);
        when(getChatHistoryUseCase.executeForMemoryExtraction(anyList(), anyInt())).thenReturn(Map.of());

        userPreferenceService.extractNightlyMemories();

        final InOrder order = inOrder(getChatHistoryUseCase);
        order.verify(getChatHistoryUseCase).executeForMemoryExtraction(longSessions.subList(0, 25), 40);
        order.verify(getChatHistoryUseCase).executeForMemoryExtraction(targets.subList(25, 125), 40);
        order.verify(getChatHistoryUseCase).executeForMemoryExtraction(shortSessions.subList(99, 101), 40);
        order.verifyNoMoreInteractions();
    }

    @Test
    void 동시성_설정은_1_이상이어야_한다() {
        ReflectionTestUtils.setField(userPreferenceService, "nightlyConcurrency", 0);
        assertThatThrownBy(userPreferenceService::extractNightlyMemories).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(getMemoryExtractionTargetsUseCase);
    }

    @Test
    void 기본값은_원래_세션_순서를_유지하고_실패한_사용자의_나머지_세션만_건너뛴다() {
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1), new MemoryExtractionTarget(2L, 21L, 1),
            new MemoryExtractionTarget(1L, 12L, 1), new MemoryExtractionTarget(2L, 22L, 1), new MemoryExtractionTarget(1L, 13L, 1)));
        when(extraction.execute(any())).thenAnswer(invocation -> {
            ExtractUserMemoriesCommand command = invocation.getArgument(0);
            if (command.conversationId().equals("12")) {
                throw new IllegalStateException();
            }
            return List.of();
        });
        when(save.execute(any())).thenReturn(true);
        assertThat(userPreferenceService.extractNightlyMemories()).containsExactlyInAnyOrder(1L, 2L);
        InOrder order = inOrder(extraction, save);
        order.verify(extraction).execute(argThat(c -> c.conversationId().equals("11")));
        order.verify(save).execute(argThat(c -> c.sessionId().equals(11L)));
        order.verify(extraction).execute(argThat(c -> c.conversationId().equals("21")));
        order.verify(save).execute(argThat(c -> c.sessionId().equals(21L)));
        order.verify(extraction).execute(argThat(c -> c.conversationId().equals("12")));
        order.verify(extraction).execute(argThat(c -> c.conversationId().equals("22")));
        verify(extraction, times(0)).execute(argThat(c -> c.conversationId().equals("13")));
    }

    @Test
    void 여덟_사용자까지_병렬_실행하고_모든_추출이_끝난_후_프로필을_계산한다() throws Exception {
        ReflectionTestUtils.setField(userPreferenceService, "nightlyConcurrency", 8);
        prepareTargets(LongStream.rangeClosed(1, 12).mapToObj(id -> new MemoryExtractionTarget(id, id, 1)).toList());
        CountDownLatch entered = new CountDownLatch(8);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        when(extraction.execute(any())).thenAnswer(invocation -> {
            int count = active.incrementAndGet();
            maximum.accumulateAndGet(count, Math::max);
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS))
                    throw new IllegalStateException("timeout");
                ExtractUserMemoriesCommand command = invocation.getArgument(0);
                if (command.userId() == 3L)
                    throw new IllegalStateException();
                return List.of();
            } finally {
                active.decrementAndGet();
            }
        });
        when(save.execute(any())).thenReturn(true);
        when(getProfileRefreshTargetsUseCase.execute()).thenReturn(List.of());
        try (var caller = Executors.newSingleThreadExecutor()) {
            var batch = caller.submit(userPreferenceService::runNightlyBatch);
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                verifyNoInteractions(personalizationProfileUseCase, getProfileRefreshTargetsUseCase);
            } finally {
                release.countDown();
            }
            batch.get(5, TimeUnit.SECONDS);
        }
        assertThat(maximum.get()).isEqualTo(8);
        verify(personalizationProfileUseCase, times(11)).executeUpdate(any());
        verify(personalizationProfileUseCase, times(0)).executeUpdate(3L);
    }

    @Test
    void 여러_조회_묶음에_걸친_같은_사용자의_저장과_호출은_순서대로_처리한다() {
        ReflectionTestUtils.setField(userPreferenceService, "nightlyConcurrency", 8);
        final List<MemoryExtractionTarget> targets = new ArrayList<>();
        targets.add(new MemoryExtractionTarget(1L, 11L, 1));
        LongStream.rangeClosed(2, 100).forEach(id -> targets.add(new MemoryExtractionTarget(id, id + 100, 1)));
        targets.add(new MemoryExtractionTarget(1L, 12L, 1));
        prepareTargets(targets);
        when(extraction.execute(any())).thenReturn(List.of());
        when(save.execute(any())).thenReturn(true);
        userPreferenceService.extractNightlyMemories();
        final InOrder order = inOrder(extraction, save);
        order.verify(extraction).execute(argThat(c -> c.conversationId().equals("11")));
        order.verify(save).execute(argThat(c -> c.sessionId().equals(11L)));
        order.verify(extraction).execute(argThat(c -> c.conversationId().equals("12")));
        order.verify(save).execute(argThat(c -> c.sessionId().equals(12L)));
    }

    @Test
    void 완료_대기중_인터럽트되면_프로필_계산을_시작하지_않는다() throws Exception {
        ReflectionTestUtils.setField(userPreferenceService, "nightlyConcurrency", 2);
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1)));
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Thread> batchThread = new AtomicReference<>();
        final AtomicBoolean restored = new AtomicBoolean();
        when(extraction.execute(any())).thenAnswer(invocation -> {
            entered.countDown();
            try {
                release.await();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
            return List.of();
        });
        try (var caller = Executors.newSingleThreadExecutor()) {
            var result = caller.submit(() -> {
                batchThread.set(Thread.currentThread());
                try {
                    userPreferenceService.runNightlyBatch();
                } finally {
                    restored.set(Thread.currentThread().isInterrupted());
                }
            });
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                batchThread.get().interrupt();
                assertThatThrownBy(() -> result.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            } finally {
                release.countDown();
            }
        }
        verifyNoInteractions(getProfileRefreshTargetsUseCase, personalizationProfileUseCase);
        assertThat(restored).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"AI_MEMORY_EXTRACTION_UNAVAILABLE", "AI_MEMORY_EXTRACTION_TIMEOUT"})
    void 일시적_장애는_2초_후_재시도해_성공할_수_있다(final ErrorCode error) {
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1)));
        when(extraction.execute(any())).thenThrow(new CoreException(error)).thenReturn(List.of());
        when(save.execute(any())).thenReturn(true);
        final long started = System.nanoTime();

        assertThat(userPreferenceService.extractNightlyMemories()).containsExactly(1L);

        assertThat(System.nanoTime() - started).isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(1900));
        verify(extraction, times(2)).execute(any());
        verify(save).execute(any());
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"AI_MEMORY_EXTRACTION_UNAVAILABLE", "AI_MEMORY_EXTRACTION_TIMEOUT"})
    void 재시도가_모두_실패하면_세_번만_호출하고_같은_사용자의_나머지_세션을_건너뛴다(final ErrorCode error) {
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1), new MemoryExtractionTarget(1L, 12L, 1),
            new MemoryExtractionTarget(2L, 21L, 1)));
        when(extraction.execute(any())).thenAnswer(invocation -> {
            final ExtractUserMemoriesCommand command = invocation.getArgument(0);
            if (command.userId().equals(1L)) {
                throw new CoreException(error);
            }
            return List.of();
        });
        when(save.execute(any())).thenReturn(true);

        assertThat(userPreferenceService.extractNightlyMemories()).containsExactly(2L);

        verify(extraction, times(3)).execute(argThat(c -> c.conversationId().equals("11")));
        verify(extraction, times(0)).execute(argThat(c -> c.conversationId().equals("12")));
        verify(extraction).execute(argThat(c -> c.conversationId().equals("21")));
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class,
        names = {"AI_SERVICE_FAILURE", "AI_MEMORY_EXTRACTION_INVALID_RESPONSE", "AI_SERVICE_UNAUTHORIZED"})
    void 재시도_대상이_아닌_오류는_한_번만_호출하고_같은_회원만_건너뛴다(final ErrorCode error) {
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1), new MemoryExtractionTarget(1L, 12L, 1),
            new MemoryExtractionTarget(2L, 21L, 1)));
        when(extraction.execute(any())).thenAnswer((final InvocationOnMock invocation) -> {
            final ExtractUserMemoriesCommand command = invocation.getArgument(0);
            if (command.userId().equals(1L)) {
                throw new CoreException(error);
            }
            return List.of();
        });
        when(save.execute(any())).thenReturn(true);

        assertThat(userPreferenceService.extractNightlyMemories()).containsExactly(2L);

        verify(extraction).execute(argThat((final ExtractUserMemoriesCommand command) -> command.conversationId().equals("11")));
        verify(extraction, times(0)).execute(argThat((final ExtractUserMemoriesCommand command) -> command.conversationId().equals("12")));
        verify(extraction).execute(argThat((final ExtractUserMemoriesCommand command) -> command.conversationId().equals("21")));
        verify(save).execute(argThat((final SaveUserMemoriesCommand command) -> command.sessionId().equals(21L)));
    }

    @Test
    void 한_사용자가_재시도_대기해도_다른_사용자는_진행한다() throws Exception {
        ReflectionTestUtils.setField(userPreferenceService, "nightlyConcurrency", 2);
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1), new MemoryExtractionTarget(2L, 21L, 1)));
        final CountDownLatch failure = new CountDownLatch(1);
        final CountDownLatch otherFinished = new CountDownLatch(1);
        final AtomicInteger attempts = new AtomicInteger();
        when(extraction.execute(any())).thenAnswer(invocation -> {
            final ExtractUserMemoriesCommand command = invocation.getArgument(0);
            if (command.userId().equals(1L) && attempts.incrementAndGet() == 1) {
                failure.countDown();
                throw new CoreException(ErrorCode.AI_MEMORY_EXTRACTION_UNAVAILABLE);
            }
            if (command.userId().equals(2L)) {
                assertThat(failure.await(5, TimeUnit.SECONDS)).isTrue();
                otherFinished.countDown();
            }
            return List.of();
        });
        when(save.execute(any())).thenReturn(true);
        try (final var caller = Executors.newSingleThreadExecutor()) {
            final var batch = caller.submit(userPreferenceService::extractNightlyMemories);
            assertThat(otherFinished.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(attempts.get()).isEqualTo(1);
            assertThat(batch.get(5, TimeUnit.SECONDS)).containsExactlyInAnyOrder(1L, 2L);
        }
    }

    @Test
    void 재시도_대기중_인터럽트되면_상태를_복원하고_추가_호출하지_않는다() throws Exception {
        prepareTargets(List.of(new MemoryExtractionTarget(1L, 11L, 1), new MemoryExtractionTarget(1L, 12L, 1)));
        final CountDownLatch failure = new CountDownLatch(1);
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final AtomicBoolean restored = new AtomicBoolean();
        when(extraction.execute(any())).thenAnswer(invocation -> {
            failure.countDown();
            throw new CoreException(ErrorCode.AI_MEMORY_EXTRACTION_TIMEOUT);
        });
        try (final var caller = Executors.newSingleThreadExecutor()) {
            final var batch = caller.submit(() -> {
                worker.set(Thread.currentThread());
                try {
                    return userPreferenceService.extractNightlyMemories();
                } finally {
                    restored.set(Thread.currentThread().isInterrupted());
                }
            });
            assertThat(failure.await(5, TimeUnit.SECONDS)).isTrue();
            worker.get().interrupt();
            assertThat(batch.get(5, TimeUnit.SECONDS)).isEmpty();
        }
        assertThat(restored).isTrue();
        verify(extraction).execute(any());
        verifyNoInteractions(save);
    }

    private void prepareCompletedOnboarding() {
        when(getOnboardingProgressUseCase.executeCompleted(new GetOnboardingProgressCommand(USER_ID)))
            .thenReturn(new OnboardingProgressResult(OnboardingStatus.COMPLETED, null, List.of(), List.of()));
    }

    private void prepareTargets(final List<MemoryExtractionTarget> targets) {
        when(getMemoryExtractionTargetsUseCase.execute()).thenReturn(targets);
        when(getChatHistoryUseCase.executeForMemoryExtraction(anyList(), anyInt())).thenAnswer(invocation -> {
            List<MemoryExtractionTarget> chunk = invocation.getArgument(0);
            return chunk.stream().collect(java.util.stream.Collectors.toMap(MemoryExtractionTarget::sessionId, target -> List.of()));
        });
        when(agreement.execute(any())).thenReturn(true);
    }

    private void assertNotCompleted(final ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.ONBOARDING_NOT_COMPLETED));
    }
}
