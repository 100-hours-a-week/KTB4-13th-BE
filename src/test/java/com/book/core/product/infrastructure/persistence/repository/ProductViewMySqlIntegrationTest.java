package com.book.core.product.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.book.core.product.application.port.ProductViewRepositoryPort;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class ProductViewMySqlIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");
    @Autowired
    private ProductViewRepositoryPort views;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 날짜별_처음과_마지막_조회_시각과_조회_횟수를_저장하고_해당_회원의_기록만_지운다() {
        final LocalDateTime noon = LocalDateTime.of(2027, 1, 1, 12, 0);
        views.record(41L, 20L, noon);
        views.record(41L, 20L, noon.plusHours(1));
        views.record(41L, 20L, noon.minusHours(1));
        views.record(41L, 20L, noon.plusDays(1));
        views.record(42L, 20L, noon);

        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*) FROM product_views
            WHERE user_id = 41 AND viewed_on = '2027-01-01' AND HOUR(first_viewed_at) = 11 AND HOUR(last_viewed_at) = 13
            """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT view_count FROM product_views WHERE user_id = 41 ORDER BY viewed_on", Integer.class))
            .containsExactly(3, 1);

        views.deleteByUserId(41L);

        assertThat(jdbc.queryForList("SELECT user_id FROM product_views", Long.class)).containsExactly(42L);
    }
}
