package com.book.core.product.infrastructure.persistence.repository;

import com.book.core.product.application.port.ProductViewRepositoryPort;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class ProductViewRepositoryAdapter implements ProductViewRepositoryPort {
    private final JdbcClient jdbc;

    @Override
    public void record(final Long userId, final Long productId, final LocalDateTime viewedAt) {
        jdbc.sql("""
            INSERT INTO product_views (user_id, product_id, viewed_at) VALUES (?, ?, ?)
            ON DUPLICATE KEY UPDATE viewed_at = GREATEST(viewed_at, ?)
            """).params(userId, productId, viewedAt, viewedAt).update();
    }
}
