package com.book.core.coupon.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class CouponTargetIndexMigrationTest {
    private static final long ROWS = 1_000L;

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Test
    void 기존_쿠폰_대상을_보존하고_대상_조회가_인덱스를_사용한다() {
        final DriverManagerDataSource dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(),
            mysql.getPassword());
        Flyway.configure().dataSource(dataSource).target("91").load().migrate();
        final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
            INSERT INTO coupon_target (coupon_id, target_type, target_id)
            WITH RECURSIVE numbers (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM numbers WHERE n < ?)
            SELECT n, 'PRODUCT', n FROM numbers
            """, ROWS);
        assertThat(explainLookup(jdbc)).containsEntry("type", "ALL");

        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc.execute("ANALYZE TABLE coupon_target");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM coupon_target", Long.class)).isEqualTo(ROWS);
        assertThat(explainLookup(jdbc)).containsEntry("key", "idx_coupon_target_type_id_deleted");
    }

    private static Map<String, Object> explainLookup(final JdbcTemplate jdbc) {
        return jdbc.queryForMap("""
            EXPLAIN SELECT * FROM coupon_target
            WHERE target_type = 'PRODUCT' AND target_id IN (20, 30) AND deleted_at IS NULL
            """);
    }
}
