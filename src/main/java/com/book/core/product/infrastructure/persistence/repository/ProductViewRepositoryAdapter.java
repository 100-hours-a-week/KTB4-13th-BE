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
            INSERT INTO product_views (user_id, product_id, viewed_on, first_viewed_at, last_viewed_at, view_count)
            VALUES (:user, :product, :day, :at, :at, 1)
            ON DUPLICATE KEY UPDATE first_viewed_at = LEAST(first_viewed_at, :at), last_viewed_at = GREATEST(last_viewed_at, :at),
                view_count = view_count + 1
            """).param("user", userId).param("product", productId).param("day", viewedAt.toLocalDate()).param("at", viewedAt).update();
    }

    @Override
    public void deleteByUserId(final Long userId) {
        jdbc.sql("DELETE FROM product_views WHERE user_id = ?").param(userId).update();
    }
}
