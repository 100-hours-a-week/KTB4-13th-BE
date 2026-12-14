package com.book.core.product.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.book.application.command.DeactivateBookCommand;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.command.ProductQuantitiesCommand;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import com.book.core.product.application.port.ProductDisplayCache;
import com.book.core.product.application.service.ProductAdminService;
import com.book.core.product.application.service.ProductService;
import com.book.core.product.domain.ProductInventory;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.awaitility.Awaitility;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@Import(ProductInventoryIntegrationTest.SqlConfiguration.class)
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class ProductInventoryIntegrationTest {
    private static final AtomicLong NEXT_ID = new AtomicLong(4_100_000L);
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");
    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);
    @Autowired
    private ProductService productService;
    @Autowired
    private ProductAdminService productAdminService;
    @Autowired
    private GetProductDetailUseCase getProductDetailUseCase;
    @Autowired
    private ProductDisplayCache displayCache;
    @Autowired
    private ProductDisplayStockReader stockReader;
    @Autowired
    private ProductDetailRepositoryPort productRepository;
    @Autowired
    private DetailSqlCapture sql;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private ReserveProductInventoryUseCase reserve;
    @Autowired
    private ReleaseProductInventoryUseCase release;
    @Autowired
    private CompleteProductInventoryUseCase complete;
    @Autowired
    private RestoreProductInventoryUseCase restore;
    @Autowired
    private InvalidateProductStockCacheUseCase invalidateStockCache;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 표시_재고는_별도_키를_사용하고_주문_예약은_현재_DB_재고를_검증한다() {
        final long productId = insertProduct(10);
        final var command = GetProductDetailCommand.of(productId);

        assertThat(productService.getProductDetail(command).stockQuantity()).isEqualTo(10);
        assertThat(redisTemplate.getExpire(stockKey(productId), TimeUnit.MILLISECONDS)).isEqualTo(-1L);
        assertThat(redisTemplate.opsForValue().get(detailKey(productId))).doesNotContain("stockQuantity", "couponIds");
        reserve.execute(quantities(productId, 3));

        assertError(() -> reserve.execute(quantities(productId, 8)), ErrorCode.INSUFFICIENT_PRODUCT_STOCK);
        awaitDisplayedStock(command, 7);
        assertThat(redisTemplate.hasKey(detailKey(productId))).isTrue();

        release.execute(quantities(productId, 3));
        awaitDisplayedStock(command, 10);
        restore.execute(quantities(productId, 2));
        awaitDisplayedStock(command, 12);

        jdbc.update("INSERT INTO product_restocks (id, product_id, quantity, status) VALUES (?, ?, 4, 'PENDING')", productId, productId);
        assertThat(productService.receiveRestock(productId)).isTrue();
        awaitDisplayedStock(command, 16);
    }

    @Test
    void Redis_무효화가_실패해도_재고_변경을_커밋하고_대기_요청을_재시도한다() throws Exception {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        assertThat(productService.getProductDisplayStock(command)).isEqualTo(10);

        assertThat(redis.execInContainer("redis-cli", "ACL", "SETUSER", "default", "-eval", "-evalsha").getStdout().strip())
            .isEqualTo("OK");
        try {
            reserve.execute(quantities(productId, 3));
            assertThat(inventory(productId)).containsExactly(10, 3);
            assertThatThrownBy(invalidateStockCache::execute).isInstanceOf(DataAccessException.class);
            assertThat(pendingInvalidations(productId)).isEqualTo(1);
            assertThat(redisTemplate.opsForValue().get(stockKey(productId))).isEqualTo("10");
        } finally {
            assertThat(redis.execInContainer("redis-cli", "ACL", "SETUSER", "default", "+eval", "+evalsha").getStdout().strip())
                .isEqualTo("OK");
        }
        awaitDisplayedStock(command, 7);
        Awaitility.await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> assertThat(pendingInvalidations(productId)).isZero());
    }

    private void awaitDisplayedStock(final GetProductDetailCommand command, final int expected) {
        Awaitility.await().atMost(Duration.ofSeconds(8))
            .untilAsserted(() -> assertThat(productService.getProductDisplayStock(command)).isEqualTo(expected));
    }

    private int pendingInvalidations(final long productId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM product_stock_invalidations WHERE product_id = ?", Integer.class, productId);
    }

    @Test
    void 상세와_재고가_캐시에_적중하면_상품과_재고를_DB에서_조회하지_않는다() {
        final long productId = insertProduct(10);
        final var command = GetProductDetailCommand.of(productId);

        final var original = sql.capture(() -> getProductDetailUseCase.execute(command));
        final var miss = sql.capture(() -> productService.getProductDetail(command));

        assertThat(original).hasSize(1);
        assertThat(original.getFirst()).contains("products", "books", "product_inventory");
        assertThat(miss.getFirst()).contains("products", "books").doesNotContain("product_inventory");
        assertThat(miss.get(1)).contains("product_inventory", "on_hand_quantity", "reserved_quantity");

        redisTemplate.opsForValue().set(stockKey(productId), "10", Duration.ofSeconds(10));
        assertThat(sql.capture(() -> productService.getProductDetail(command)))
            .allSatisfy(statement -> assertThat(statement).doesNotContain("products ", "books ", "product_inventory "));
        assertThat(sql.capture(() -> productService.getProductDetailWithoutStock(command)))
            .allSatisfy(statement -> assertThat(statement).doesNotContain("products ", "books ", "product_inventory "));
        assertThat(sql.capture(() -> productService.getProductDisplayStock(command))).isEmpty();
    }

    @Test
    void 재고_행이_없으면_초기_수량을_표시하고_캐시_미스_SQL로_활성_상태를_확인한다() {
        final long productId = NEXT_ID.incrementAndGet();
        insertBookAndProduct(productId);
        final var command = GetProductDetailCommand.of(productId);

        final var stockSql = sql
            .capture(() -> assertThat(productService.getProductDisplayStock(command)).isEqualTo(ProductInventory.INITIAL_ON_HAND_QUANTITY));
        assertThat(stockSql).hasSize(1).allSatisfy(statement -> assertThat(statement)
            .contains("products", "books", "product_inventory", "reserved_quantity"));
    }

    @Test
    void 쿠폰_ID_캐시가_만료되면_변경된_상품_쿠폰_대상을_조회한다() {
        final long productId = insertProduct(10);
        final long couponId = NEXT_ID.incrementAndGet();
        jdbc.update("""
            INSERT INTO coupon (id, name, type, discount, max_use_count, min_order_amount,
                                total_quantity, issued_quantity, starts_at, expired_at)
            VALUES (?, '상품 쿠폰', 'FIXED_AMOUNT', 1000, 1, 0, 1, 0, '2000-01-01', '2099-01-01')
            """, couponId);
        jdbc.update("INSERT INTO coupon_target (coupon_id, target_type, target_id) VALUES (?, 'PRODUCT', ?)", couponId, productId);
        final var command = GetProductDetailCommand.of(productId);
        final var cacheKey = "product-coupon-ids:" + productId;

        assertThat(productService.getProductDetail(command).couponIds()).containsExactly(couponId);
        assertThat(redisTemplate.getExpire(cacheKey, TimeUnit.MILLISECONDS)).isBetween(1L, 10_000L);
        jdbc.update("UPDATE coupon_target SET deleted_at = NOW(6) WHERE coupon_id = ?", couponId);

        assertThat(productService.getProductDetail(command).couponIds()).containsExactly(couponId);
        redisTemplate.expire(cacheKey, Duration.ZERO);
        assertThat(productService.getProductDetail(command).couponIds()).isEmpty();
    }

    @Test
    void 관리자가_상품을_비활성화하면_두_캐시를_비우고_조회에서_숨긴다() {
        final long productId = insertProduct(10);
        final var detail = GetProductDetailCommand.of(productId);
        final var deactivate = new DeactivateProductCommand(productId);
        productService.getProductDetail(detail);
        redisTemplate.opsForValue().set(stockKey(productId), "10", Duration.ofMinutes(1));

        productAdminService.deactivateProduct(deactivate);
        productAdminService.deactivateProduct(deactivate);

        assertThat(redisTemplate.hasKey(detailKey(productId))).isFalse();
        assertThat(redisTemplate.hasKey(stockKey(productId))).isFalse();
        assertError(() -> productService.getProductDetail(detail), ErrorCode.PRODUCT_NOT_FOUND);
        assertError(() -> productService.getProductDetailWithoutStock(detail), ErrorCode.PRODUCT_NOT_FOUND);
        assertError(() -> productService.getProductDisplayStock(detail), ErrorCode.PRODUCT_NOT_FOUND);
    }

    @Test
    void 관리자가_도서를_비활성화하면_연결_상품의_두_캐시를_비우고_조회에서_숨긴다() {
        final long productId = NEXT_ID.incrementAndGet();
        final long bookId = NEXT_ID.incrementAndGet();
        insertBookAndProduct(productId, bookId);
        final var detail = GetProductDetailCommand.of(productId);
        final var deactivate = new DeactivateBookCommand(bookId);
        productService.getProductDetail(detail);
        redisTemplate.opsForValue().set(stockKey(productId), "20", Duration.ofMinutes(1));

        productAdminService.deactivateBook(deactivate);
        productAdminService.deactivateBook(deactivate);

        assertThat(redisTemplate.hasKey(detailKey(productId))).isFalse();
        assertThat(redisTemplate.hasKey(stockKey(productId))).isFalse();
        assertError(() -> productService.getProductDetail(detail), ErrorCode.PRODUCT_NOT_FOUND);
        assertError(() -> productService.getProductDetailWithoutStock(detail), ErrorCode.PRODUCT_NOT_FOUND);
        assertError(() -> productService.getProductDisplayStock(detail), ErrorCode.PRODUCT_NOT_FOUND);
    }

    @Test
    void 비활성화_이전에_읽은_상품_정보는_커밋_이후_캐시에_다시_저장되지_않는다() throws Exception {
        final long productId = insertProduct(10);
        final var detail = GetProductDetailCommand.of(productId);
        final var snapshot = productRepository.findActiveDetail(productId).orElseThrow();
        final var loaded = new CountDownLatch(1);
        final var resume = new CountDownLatch(1);

        try (var executor = Executors.newSingleThreadExecutor()) {
            final var pendingRead = executor.submit(() -> displayCache.getDetail(productId, () -> {
                loaded.countDown();
                await(resume);
                return snapshot;
            }));
            try {
                assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
                productAdminService.deactivateProduct(new DeactivateProductCommand(productId));
                assertError(() -> productService.getProductDetailWithoutStock(detail), ErrorCode.PRODUCT_NOT_FOUND);
            } finally {
                resume.countDown();
            }
            assertThat(pendingRead.get(5, TimeUnit.SECONDS)).isEqualTo(snapshot);
        }

        assertThat(redisTemplate.hasKey(detailKey(productId))).isFalse();
    }

    @Test
    void 상품_비활성화_이후_재고_요청은_이전_세대의_조회_결과를_공유하지_않는다() throws Exception {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        final CountDownLatch loaded = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> pendingRead = executor.submit(() -> displayCache.getStock(productId, () -> {
                final int quantity = stockReader.execute(productId);
                loaded.countDown();
                await(resume);
                return quantity;
            }));
            try {
                await(loaded);
                productAdminService.deactivateProduct(new DeactivateProductCommand(productId));
                final Future<?> nextRead = executor.submit(
                    () -> assertError(() -> productService.getProductDisplayStock(command), ErrorCode.PRODUCT_NOT_FOUND));
                nextRead.get(2, TimeUnit.SECONDS);
            } finally {
                resume.countDown();
            }
            assertThat(pendingRead.get(5, TimeUnit.SECONDS)).isEqualTo(10);
        }

        assertThat(redisTemplate.hasKey(stockKey(productId))).isFalse();
    }

    @Test
    void 예약_이전에_읽은_수량은_무효화_이후_Redis에_다시_저장되지_않는다() throws Exception {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        final CountDownLatch loaded = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> pendingRead = executor.submit(() -> displayCache.getStock(productId, () -> {
                final int quantity = stockReader.execute(productId);
                loaded.countDown();
                await(resume);
                return quantity;
            }));
            try {
                await(loaded);
                reserve.execute(quantities(productId, 3));
                Awaitility.await().atMost(Duration.ofSeconds(3))
                    .untilAsserted(() -> assertThat(redisTemplate.hasKey("product-cache-generation:{" + productId + "}")).isFalse());
            } finally {
                resume.countDown();
            }
            assertThat(pendingRead.get(5, TimeUnit.SECONDS)).isEqualTo(10);
        }

        assertThat(redisTemplate.hasKey(stockKey(productId))).isFalse();
        assertThat(productService.getProductDisplayStock(command)).isEqualTo(7);
    }

    @Test
    void 캐시_무효화를_시작할_수_없으면_비활성화를_롤백한다() {
        final long productId = insertProduct(10);
        final var detail = GetProductDetailCommand.of(productId);
        final String invalidatorsKey = "product-cache-invalidators:{" + productId + "}";
        redisTemplate.opsForValue().set(invalidatorsKey, "wrong-type", Duration.ofMinutes(1));

        assertError(() -> productAdminService.deactivateProduct(new DeactivateProductCommand(productId)),
            ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE);

        assertThat(productService.getProductDisplayStock(detail)).isEqualTo(10);
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private static String detailKey(final long productId) {
        return "product:{" + productId + "}";
    }

    private static String stockKey(final long productId) {
        return "product-stock:{" + productId + "}";
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SqlConfiguration {
        @Bean
        DetailSqlCapture detailSqlCapture() {
            return new DetailSqlCapture();
        }

        @Bean
        HibernatePropertiesCustomizer statementInspector(final DetailSqlCapture capture) {
            return properties -> properties.put("hibernate.session_factory.statement_inspector", capture);
        }
    }

    private static final class DetailSqlCapture implements StatementInspector {
        private final ThreadLocal<List<String>> statements = new ThreadLocal<>();

        List<String> capture(final Runnable read) {
            final List<String> captured = new ArrayList<>();
            statements.set(captured);
            try {
                read.run();
                return captured;
            } finally {
                statements.remove();
            }
        }

        @Override
        public String inspect(final String statement) {
            final var captured = statements.get();
            if (captured != null) {
                captured.add(statement);
            }
            return statement;
        }
    }

    @Test
    void 예약_결제_확정_취소_복구는_예약과_보유_재고를_정해진_만큼만_바꾼다() {
        final long productId = insertProduct(10);

        reserve.execute(quantities(productId, 4));
        assertThat(inventory(productId)).containsExactly(10, 4);
        release.execute(quantities(productId, 1));
        assertThat(inventory(productId)).containsExactly(10, 3);
        complete.execute(quantities(productId, 3));
        assertThat(inventory(productId)).containsExactly(7, 0);
        restore.execute(quantities(productId, 2));
        assertThat(inventory(productId)).containsExactly(9, 0);
    }

    @Test
    void 한_상품이라도_조건을_만족하지_못하면_모든_상품의_변경을_롤백한다() {
        final long first = insertProduct(5);
        final long second = insertProduct(1);

        assertError(() -> reserve.execute(new ProductQuantitiesCommand(Map.of(first, 2, second, 2))), ErrorCode.INSUFFICIENT_PRODUCT_STOCK);
        assertError(() -> release.execute(quantities(first, 1)), ErrorCode.ORDER_DATA_INCONSISTENT);
        assertError(() -> complete.execute(quantities(first, 1)), ErrorCode.ORDER_DATA_INCONSISTENT);
        assertError(() -> restore.execute(quantities(NEXT_ID.incrementAndGet(), 1)), ErrorCode.ORDER_DATA_INCONSISTENT);

        assertThat(inventory(first)).containsExactly(5, 0);
        assertThat(inventory(second)).containsExactly(1, 0);
        assertThat(pendingInvalidations(first)).isZero();
        assertThat(pendingInvalidations(second)).isZero();
    }

    @Test
    void 동시에_예약해도_판매_가능_수량을_넘지_않고_품절_임박_진입은_한_번만_판정한다() throws Exception {
        final long productId = insertProduct(5);
        final AtomicInteger lowStockEntries = new AtomicInteger();
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
            for (int index = 0; index < 20; index++) {
                results.add(executor.submit((Callable<Boolean>) () -> {
                    start.await();
                    try {
                        if (!reserve.execute(quantities(productId, 1)).isEmpty()) {
                            lowStockEntries.incrementAndGet();
                        }
                        return true;
                    } catch (final CoreException exception) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int reserved = 0;
            for (final Future<Boolean> result : results) {
                if (result.get()) {
                    reserved++;
                }
            }
            assertThat(reserved).isEqualTo(5);
        }
        assertThat(inventory(productId)).containsExactly(5, 5);
        assertThat(lowStockEntries).hasValue(1);
    }

    @Test
    void 예약_후_판매_가능_재고가_3개_이하로_처음_내려갈_때만_남은_수량을_반환한다() {
        final long productId = insertProduct(5);

        assertThat(reserve.execute(quantities(productId, 2))).containsExactly(Map.entry(productId, 3));
        assertThat(reserve.execute(quantities(productId, 1))).isEmpty();
        assertThat(reserve.execute(quantities(productId, 1))).isEmpty();
        release.execute(quantities(productId, 3));
        assertThat(reserve.execute(quantities(productId, 2))).containsExactly(Map.entry(productId, 2));

        assertThat(inventory(productId)).containsExactly(5, 3);
    }

    @Test
    void 재고_행이_없는_상품은_기본_재고로_예약한다() {
        final long productId = NEXT_ID.incrementAndGet();
        insertBookAndProduct(productId);

        reserve.execute(quantities(productId, 2));

        assertThat(jdbc.queryForMap(
            "SELECT on_hand_quantity, reserved_quantity, reorder_point, target_stock FROM product_inventory " + "WHERE product_id = ?",
            productId)).containsEntry("on_hand_quantity", 20).containsEntry("reserved_quantity", 2).containsEntry("reorder_point", 3)
            .containsEntry("target_stock", 20);
    }

    private long insertProduct(final int onHandQuantity) {
        final long productId = NEXT_ID.incrementAndGet();
        insertBookAndProduct(productId);
        jdbc.update("INSERT INTO product_inventory (product_id, on_hand_quantity) VALUES (?, ?)", productId, onHandQuantity);
        return productId;
    }

    private void insertBookAndProduct(final long productId) {
        insertBookAndProduct(productId, productId);
    }

    private void insertBookAndProduct(final long productId, final long bookId) {
        jdbc.update("""
            INSERT INTO books (id, title, author, publisher, category, published_at)
            VALUES (?, '책', '작가', '출판사', '소설', '2026-01-01')
            """, bookId);
        jdbc.update("""
            INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price)
            VALUES (?, ?, '상품', 20000, 18000, 10000)
            """, productId, bookId);
    }

    private List<Integer> inventory(final long productId) {
        return jdbc.queryForObject("SELECT on_hand_quantity, reserved_quantity FROM product_inventory WHERE product_id = ?",
            (final ResultSet resultSet, final int row) -> List.of(resultSet.getInt(1), resultSet.getInt(2)), productId);
    }

    private static ProductQuantitiesCommand quantities(final long productId, final int quantity) {
        return new ProductQuantitiesCommand(Map.of(productId, quantity));
    }

    private static void assertError(final Runnable call, final ErrorCode errorCode) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(errorCode));
    }
}
