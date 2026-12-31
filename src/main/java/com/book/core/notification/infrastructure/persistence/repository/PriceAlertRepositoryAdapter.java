package com.book.core.notification.infrastructure.persistence.repository;

import com.book.core.notification.application.port.PriceAlertRepositoryPort;
import com.book.core.notification.application.result.CouponAlertScan;
import com.book.core.notification.application.result.PriceAlertJob;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class PriceAlertRepositoryAdapter implements PriceAlertRepositoryPort {
    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    @Override
    public Optional<CouponAlertScan> lockNextScan(final LocalDateTime now) {
        return jdbc.sql("""
            SELECT coupon_id, starts_at, product_cursor, user_cursor FROM coupon_alert_scan
            WHERE completed = false AND starts_at <= ? ORDER BY starts_at, coupon_id LIMIT 1 FOR UPDATE
            """).param(now).query(CouponAlertScan.class).optional();
    }

    @Override
    public Optional<Long> nextProduct(final CouponAlertScan scan) {
        return jdbc.sql("""
            SELECT p.id FROM (
                SELECT target_id AS product_id FROM coupon_target
                WHERE coupon_id = :coupon AND target_type = 'PRODUCT' AND deleted_at IS NULL AND target_id > :cursor
                UNION
                SELECT pc.product_id FROM coupon_target t JOIN product_category pc ON pc.category_id = t.target_id
                WHERE t.coupon_id = :coupon AND t.target_type = 'PRODUCT_CATEGORY' AND t.deleted_at IS NULL
                    AND pc.deleted_at IS NULL AND pc.product_id > :cursor
            ) targets JOIN products p ON p.id = targets.product_id JOIN books b ON b.id = p.book_id
            JOIN product_inventory i ON i.product_id = p.id JOIN coupon c ON c.id = :coupon
            WHERE p.deleted_at IS NULL AND b.deleted_at IS NULL AND i.on_hand_quantity > i.reserved_quantity
                AND c.deleted_at IS NULL
            ORDER BY p.id LIMIT 1
            """).param("coupon", scan.couponId()).param("cursor", scan.productCursor()).query(Long.class).optional();
    }

    @Override
    public List<Long> interestedUsers(final CouponAlertScan scan, final long productId, final int limit) {
        return jdbc.sql("""
            SELECT DISTINCT u.id FROM (
                SELECT c.user_id FROM carts c JOIN cart_item i ON c.id = i.cart_id
                WHERE i.product_id = :product AND i.deleted_at IS NULL AND c.deleted_at IS NULL AND c.user_id > :cursor
                UNION ALL
                SELECT l.user_id FROM user_library_books l JOIN products p ON p.book_id = l.book_id
                WHERE p.id = :product AND l.deleted_at IS NULL AND l.user_id > :cursor
                UNION ALL
                SELECT user_id FROM product_views WHERE product_id = :product AND user_id > :cursor
                    AND last_viewed_at >= :since AND first_viewed_at <= :start
            ) interested JOIN users u ON u.id = interested.user_id
            WHERE u.deleted_at IS NULL ORDER BY u.id LIMIT :size
            """).param("product", productId).param("cursor", scan.userCursor()).param("since", scan.startsAt().minusDays(30))
            .param("start", scan.startsAt()).param("size", limit).query(Long.class).list();
    }

    @Override
    public void enqueue(final CouponAlertScan scan, final long productId, final List<Long> users) {
        batch.batchUpdate("""
            INSERT INTO price_alert_jobs (starts_at, user_id, product_id, next_attempt_at) VALUES (?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE id = id
            """, users, users.size(), (final PreparedStatement statement, final Long userId) -> {
            statement.setObject(1, scan.startsAt());
            statement.setLong(2, userId);
            statement.setLong(3, productId);
            statement.setObject(4, scan.startsAt());
        });
    }

    @Override
    public void advance(final CouponAlertScan scan, final long productId, final long userId, final boolean completed) {
        jdbc.sql("UPDATE coupon_alert_scan SET product_cursor=?, user_cursor=?, completed=? WHERE coupon_id=?")
            .params(productId, userId, completed, scan.couponId()).update();
    }

    @Override
    public List<PriceAlertJob> due(final LocalDateTime now, final int limit) {
        return jdbc.sql("""
            SELECT id, starts_at, user_id, product_id, failures FROM price_alert_jobs
            WHERE state='PENDING' AND next_attempt_at <= ? ORDER BY next_attempt_at, id LIMIT ?
            """).params(now, limit).query(PriceAlertJob.class).list();
    }

    @Override
    public boolean complete(final PriceAlertJob job, final String state) {
        return jdbc.sql("UPDATE price_alert_jobs SET state=? WHERE id=? AND state='PENDING' AND failures=?")
            .params(state, job.id(), job.failures()).update() == 1;
    }

    @Override
    public boolean fail(final PriceAlertJob job, final LocalDateTime retryAt) {
        if (retryAt == null) {
            return complete(job, "FAILED");
        }
        return jdbc.sql("""
            UPDATE price_alert_jobs SET failures=failures+1, next_attempt_at=? WHERE id=? AND state='PENDING' AND failures=?
            """).params(retryAt, job.id(), job.failures()).update() == 1;
    }

    @Override
    public Set<Long> startingCoupons(final LocalDateTime startsAt, final Set<Long> couponIds) {
        return Set.copyOf(jdbc.sql("SELECT coupon_id FROM coupon_alert_scan WHERE starts_at=:start AND coupon_id IN (:ids)")
            .param("start", startsAt).param("ids", couponIds).query(Long.class).list());
    }
}
