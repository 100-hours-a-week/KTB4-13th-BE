package com.book.core.product.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.core.product.application.port.ProductViewRepositoryPort;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class RecordProductViewUseCase {
    private final ProductViewRepositoryPort views;
    private final Clock clock;

    @Async("productViewExecutor")
    @Transactional
    public void execute(final Long userId, final Long productId) {
        views.record(userId, productId, LocalDateTime.now(clock));
    }
}
