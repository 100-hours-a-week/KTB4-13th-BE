package com.book.core.product.application.port;

import java.time.LocalDateTime;

public interface ProductViewRepositoryPort {
    void record(Long userId, Long productId, LocalDateTime viewedAt);

    void deleteByUserId(Long userId);
}
