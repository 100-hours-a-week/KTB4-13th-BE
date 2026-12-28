package com.book.core.recommendation.application.command;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class GetRecommendationCardCommandTest {
    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void 사용자_ID가_유효하지_않으면_요청을_거부한다(final Long userId) {
        assertThatThrownBy(() -> new GetRecommendationCardCommand(userId, 10L)).isInstanceOf(CoreException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void 추천_카드_ID가_유효하지_않으면_요청을_거부한다(final Long recommendationCardId) {
        assertThatThrownBy(() -> new GetRecommendationCardCommand(42L, recommendationCardId)).isInstanceOf(CoreException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.INVALID_REQUEST);
    }
}
