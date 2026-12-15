package com.book.core.product.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;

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
class ProductInventoryBackfillIntegrationTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Test
    void 활성_상품의_누락된_재고만_수량_0으로_생성한다() {
        final var dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(dataSource).target("90").load().migrate();
        final var jdbc = new JdbcTemplate(dataSource);
        insertBookAndProduct(jdbc, 810001L);
        insertBookAndProduct(jdbc, 810002L);
        insertBookAndProduct(jdbc, 810003L);
        insertBookAndProduct(jdbc, 810004L);
        jdbc.update("UPDATE products SET deleted_at = NOW(6) WHERE id = 810003");
        jdbc.update("UPDATE books SET deleted_at = NOW(6) WHERE id = 810004");
        jdbc.update("INSERT INTO product_inventory (product_id, on_hand_quantity, reserved_quantity) VALUES (810002, 13, 4)");

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForList("""
            SELECT CONCAT(product_id, ':', on_hand_quantity, ':', reserved_quantity)
            FROM product_inventory
            WHERE product_id BETWEEN 810001 AND 810004
            ORDER BY product_id
            """, String.class)).containsExactly("810001:0:0", "810002:13:4");
        assertThat(jdbc.queryForList("SELECT product_id FROM product_stock_invalidations", Long.class))
            .containsExactly(810001L);
    }

    private static void insertBookAndProduct(final JdbcTemplate jdbc, final long id) {
        jdbc.update("""
            INSERT INTO books (id, title, author, publisher, category, published_at)
            VALUES (?, '책', '저자', '출판사', '소설', '2026-01-01')
            """, id);
        jdbc.update("""
            INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price)
            VALUES (?, ?, '상품', 20000, 18000, 10000)
            """, id, id);
    }
}
