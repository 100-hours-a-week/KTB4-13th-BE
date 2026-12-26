package com.book.core.product.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.command.ProductListSort;
import com.book.core.product.application.command.ProductQuantitiesCommand;
import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.port.ProductDetailRepositoryPort;
import com.book.core.product.application.port.ProductInventoryRepositoryPort;
import com.book.core.product.application.port.ProductStockCache;
import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.application.service.ProductService;
import com.book.core.product.domain.ProductInventory;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
    @Qualifier("redisProductDetailCache")
    private ProductDetailCache redisDetailCache;
    @Autowired
    private ProductStockCache stockCache;
    @Autowired
    private ProductDetailRepositoryPort productRepository;
    @Autowired
    private ProductInventoryRepositoryPort inventoryRepository;
    @Autowired
    private GetProductDetailUseCase getProductDetailUseCase;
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
    private JdbcTemplate jdbc;

    @Test
    void 상세와_재고가_캐시에_적중하면_상품과_재고를_DB에서_조회하지_않는다() {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);

        final List<String> original = sql.capture(() -> getProductDetailUseCase.execute(command));
        final List<String> detailMiss = sql.capture(() -> productService.getProductDetail(command));
        final List<String> stockMiss = sql.capture(() -> productService.getProductStock(command));

        assertThat(original).hasSize(1);
        assertThat(original.getFirst()).contains("products", "books", "product_inventory");
        assertThat(detailMiss.getFirst()).contains("products", "books");
        assertThat(detailMiss).allSatisfy(statement -> assertThat(statement).doesNotContain("product_inventory"));
        assertThat(stockMiss).hasSize(1);
        assertThat(stockMiss.getFirst()).contains("product_inventory", "on_hand_quantity", "reserved_quantity");

        assertThat(String.valueOf(redisTemplate.opsForHash().get(detailKey(productId), "value"))).doesNotContain("stockQuantity",
            "couponIds");
        assertThat(redisTemplate.getExpire(detailKey(productId), TimeUnit.MILLISECONDS))
            .isBetween(TimeUnit.HOURS.toMillis(23), TimeUnit.DAYS.toMillis(1));
        assertThat(redisTemplate.getExpire(stockKey(productId), TimeUnit.MILLISECONDS)).isBetween(1L, 2_000L);

        redisTemplate.opsForValue().set(stockKey(productId), "10", Duration.ofSeconds(10));
        assertThat(sql.capture(() -> productService.getProductDetail(command)))
            .allSatisfy(statement -> assertThat(statement).doesNotContain("products ", "books ", "product_inventory "));
        assertThat(sql.capture(() -> productService.getProductStock(command))).isEmpty();
    }

    @Test
    void 표시_재고가_늦게_바뀌어도_주문_예약은_현재_DB_재고를_검증한다() {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        assertThat(productService.getProductStock(command)).isEqualTo(10);

        reserve.execute(quantities(productId, 3));

        assertError(() -> reserve.execute(quantities(productId, 8)), ErrorCode.INSUFFICIENT_PRODUCT_STOCK);
        awaitDisplayedStock(command, 7);
    }

    @Test
    void 분리한_상세와_재고는_기존_가용_수량과_상품_활성_조건을_유지한다() {
        final long productId = NEXT_ID.incrementAndGet();
        insertBookAndProduct(productId);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);

        assertThat(productService.getProductDetail(command).detail().productId()).isEqualTo(productId);
        assertThat(productService.getProductStock(command)).isEqualTo(ProductInventory.INITIAL_ON_HAND_QUANTITY);
        reserve.execute(quantities(productId, 3));
        awaitDisplayedStock(command, 17);

        jdbc.update("UPDATE products SET deleted_at = NOW(6) WHERE id = ?", productId);
        assertInactiveProduct(command);

        jdbc.update("UPDATE products SET deleted_at = NULL WHERE id = ?", productId);
        assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND);
        redisTemplate.delete(detailKey(productId));
        awaitVisibleDetail(command);
        jdbc.update("UPDATE books SET deleted_at = NOW(6) WHERE id = ?", productId);
        assertInactiveProduct(command);
    }

    @Test
    void 읽지_못하는_상세_캐시는_삭제하고_다음_조회에서_다시_저장한다() {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        redisTemplate.opsForValue().set(detailKey(productId), "{broken");

        assertThat(productService.getProductDetail(command).detail().productId()).isEqualTo(productId);
        assertThat(redisTemplate.hasKey(detailKey(productId))).isFalse();

        Awaitility.await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> {
            assertThat(productService.getProductDetail(command).detail().productId()).isEqualTo(productId);
            assertThat(String.valueOf(redisTemplate.opsForHash().get(detailKey(productId), "value")))
                .contains("\"productId\":" + productId);
        });
    }

    @Test
    void 관리자가_상품을_비활성화하면_Redis_캐시를_비우고_상세는_로컬_캐시_만료_뒤_숨긴다() {
        final long productId = insertProduct(10);
        final GetProductDetailCommand detail = GetProductDetailCommand.of(productId);
        final DeactivateProductCommand deactivate = new DeactivateProductCommand(productId);
        productService.getProductDetail(detail);
        redisTemplate.opsForValue().set(stockKey(productId), "10", Duration.ofMinutes(1));

        productService.deactivateProduct(deactivate);
        productService.deactivateProduct(deactivate);

        assertThat(redisTemplate.hasKey(detailKey(productId))).isFalse();
        assertThat(redisTemplate.hasKey(stockKey(productId))).isFalse();
        awaitHiddenDetail(detail);
        assertError(() -> productService.getProductStock(detail), ErrorCode.PRODUCT_NOT_FOUND);
    }

    @Test
    void 비활성화_이전에_읽은_상품_정보는_커밋_이후_캐시에_다시_저장되지_않는다() throws Exception {
        final long productId = insertProduct(10);
        final GetProductDetailCommand detail = GetProductDetailCommand.of(productId);
        final ProductDetail snapshot = productRepository.findActiveDetail(productId).orElseThrow();
        final CountDownLatch loaded = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            final Future<Optional<ProductDetail>> pendingRead = executor.submit(() -> redisDetailCache.getDetail(productId, () -> {
                loaded.countDown();
                await(resume);
                return Optional.of(snapshot);
            }));
            try {
                assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
                productService.deactivateProduct(new DeactivateProductCommand(productId));
                assertError(() -> productService.getProductDetail(detail), ErrorCode.PRODUCT_NOT_FOUND);
            } finally {
                resume.countDown();
            }
            assertThat(pendingRead.get(5, TimeUnit.SECONDS)).contains(snapshot);
        }

        assertThat(redisTemplate.opsForHash().get(detailKey(productId), "value")).isEqualTo("null");
    }

    @Test
    void 비활성화된_상품을_반복_조회해도_상품_DB는_한_번만_조회한다() {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        productService.deactivateProduct(new DeactivateProductCommand(productId));

        final List<String> first = sql.capture(
            () -> assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND));
        final List<String> second = sql.capture(
            () -> assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND));

        assertThat(first).anySatisfy(statement -> assertThat(statement).contains("products", "books"));
        assertThat(second).allSatisfy(statement -> assertThat(statement).doesNotContain("products ", "books "));
        assertThat(redisTemplate.getExpire(detailKey(productId), TimeUnit.MILLISECONDS)).isBetween(1L, TimeUnit.MINUTES.toMillis(1));
    }

    @Test
    void 등록_전에_조회한_상품_ID는_없음_캐시가_만료된_뒤에_보인다() {
        final long productId = NEXT_ID.incrementAndGet();
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND);

        insertBookAndProduct(productId);

        assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND);
        redisTemplate.delete(detailKey(productId));
        awaitVisibleDetail(command);
    }

    @Test
    void 상품_비활성화_이후_재고_요청은_이전_세대의_조회_결과를_공유하지_않는다() throws Exception {
        final long productId = insertProduct(10);
        final GetProductDetailCommand command = GetProductDetailCommand.of(productId);
        final CountDownLatch loaded = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> pendingRead = executor.submit(() -> stockCache.getStock(productId, () -> {
                final int quantity = inventoryRepository.findAvailableQuantityForActiveProduct(productId).orElseThrow();
                loaded.countDown();
                await(resume);
                return quantity;
            }));
            try {
                await(loaded);
                productService.deactivateProduct(new DeactivateProductCommand(productId));
                final Future<?> nextRead = executor.submit(
                    () -> assertError(() -> productService.getProductStock(command), ErrorCode.PRODUCT_NOT_FOUND));
                nextRead.get(2, TimeUnit.SECONDS);
            } finally {
                resume.countDown();
            }
            assertThat(pendingRead.get(5, TimeUnit.SECONDS)).isEqualTo(10);
        }

        assertThat(redisTemplate.hasKey(stockKey(productId))).isFalse();
    }

    @Test
    void 인기순_첫_페이지_캐시는_적중_시_DB를_조회하지_않고_스냅샷_갱신과_상품_비활성화_시_무효화된다() {
        final long firstProductId = insertProduct(10);
        final long secondProductId = insertProduct(10);
        productService.refreshProductPopularitySnapshot();
        final GetProductsCommand command = new GetProductsCommand(null, null, null, ProductListSort.POPULARITY, null, 20);

        final List<String> missSql = sql.capture(() -> productService.getProducts(command));
        assertThat(missSql).isNotEmpty();

        final List<String> hitSql = sql.capture(() -> productService.getProducts(command));
        assertThat(hitSql).isEmpty();

        final long thirdProductId = insertProduct(10);
        assertThat(productService.getProducts(command).items()).extracting(item -> item.itemId()).doesNotContain(thirdProductId);

        productService.refreshProductPopularitySnapshot();
        assertThat(productService.getProducts(command).items()).extracting(item -> item.itemId())
            .contains(firstProductId, secondProductId, thirdProductId);

        productService.deactivateProduct(new DeactivateProductCommand(thirdProductId));
        assertThat(productService.getProducts(command).items()).extracting(item -> item.itemId())
            .doesNotContain(thirdProductId);
    }

    private void assertInactiveProduct(final GetProductDetailCommand command) {
        assertThat(redisTemplate.hasKey(detailKey(command.productId()))).isTrue();
        Awaitility.await().atMost(Duration.ofSeconds(8))
            .untilAsserted(() -> assertError(() -> productService.getProductStock(command), ErrorCode.PRODUCT_NOT_FOUND));
        // DB만 직접 바꾸면 상세 캐시가 남으므로 Redis를 지운 뒤 확인합니다.
        redisTemplate.delete(detailKey(command.productId()));
        // 로컬 캐시가 만료된 뒤 DB를 다시 조회해 Redis에 저장할 때까지 확인합니다.
        Awaitility.await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> {
            assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND);
            assertThat(redisTemplate.opsForHash().get(detailKey(command.productId()), "value")).isEqualTo("null");
        });
    }

    private void awaitHiddenDetail(final GetProductDetailCommand command) {
        Awaitility.await().atMost(Duration.ofSeconds(3))
            .untilAsserted(() -> assertError(() -> productService.getProductDetail(command), ErrorCode.PRODUCT_NOT_FOUND));
    }

    private void awaitVisibleDetail(final GetProductDetailCommand command) {
        Awaitility.await().atMost(Duration.ofSeconds(3)).ignoreExceptionsInstanceOf(CoreException.class)
            .untilAsserted(() -> assertThat(productService.getProductDetail(command).detail().productId()).isEqualTo(command.productId()));
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private void awaitDisplayedStock(final GetProductDetailCommand command, final int expected) {
        Awaitility.await().atMost(Duration.ofSeconds(8))
            .untilAsserted(() -> assertThat(productService.getProductStock(command)).isEqualTo(expected));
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
            final List<String> captured = statements.get();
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
        jdbc.update("""
            INSERT INTO books (id, title, author, publisher, category, published_at)
            VALUES (?, '책', '작가', '출판사', '소설', '2026-01-01')
            """, productId);
        jdbc.update("""
            INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price)
            VALUES (?, ?, '상품', 20000, 18000, 10000)
            """, productId, productId);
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
