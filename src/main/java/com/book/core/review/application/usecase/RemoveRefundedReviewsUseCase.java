package com.book.core.review.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.cancel.application.event.OrderItemsFullyRefunded;
import com.book.core.point.application.usecase.DeductPointUseCase;
import com.book.core.point.domain.enums.PointType;
import com.book.core.review.application.ReviewHistoryRecorder;
import com.book.core.review.application.port.ReviewRepositoryPort;
import com.book.core.review.application.result.ReviewProcessResult;
import com.book.core.review.domain.Review;
import com.book.core.review.domain.ReviewFormat;
import com.book.core.review.domain.ReviewKey;
import com.book.core.review.domain.enums.ReviewEventType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class RemoveRefundedReviewsUseCase {
    private final ReviewRepositoryPort reviews;
    private final ReviewHistoryRecorder historyRecorder;
    private final DeductPointUseCase deductPoints;

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void execute(final OrderItemsFullyRefunded event) {
        final var reviewKeys = event.orderItemIds().stream().map(ReviewKey::forOrderItem).toList();
        for (final Review review : reviews.findActiveByKeysForUpdate(event.userId(), reviewKeys)) {
            review.delete();
            historyRecorder.record(review.id(), ReviewEventType.DELETE);
            final var result = new ReviewProcessResult(review.id(), ReviewFormat.TEXT);
            deductPoints.reclaim(event.userId(), PointType.REVIEW, result.id(), result.pointAmount());
        }
    }
}
