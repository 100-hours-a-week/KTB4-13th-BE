package com.book.core.recommendation.application.command;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;

public record GetRecommendationCardCommand(Long userId, Long recommendationCardId) {
    public GetRecommendationCardCommand {
        if (userId == null || userId <= 0) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        if (recommendationCardId == null || recommendationCardId <= 0) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
    }
}
