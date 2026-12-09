package com.book.core.cart.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.cart.application.command.AddCartItemCommand;
import com.book.core.cart.application.port.CartAddRequestRepositoryPort;
import com.book.core.cart.application.port.CartRepositoryPort;
import com.book.core.cart.application.service.CartService;
import com.book.core.cart.domain.CartAddRequest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class CartAddIdempotencyIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    CartRepositoryPort carts;

    @Autowired
    CartAddRequestRepositoryPort requests;

    @Autowired
    CartService cartService;

    @Test
    void 같은_키를_다시_보내면_한_번만_담는다() {
        final long id = 1_600_000L;
        createCartAndProduct(id, 500);

        cartService.addCartItem(new AddCartItemCommand(id, id, 2, "key"));
        cartService.addCartItem(new AddCartItemCommand(id, id, 2, "key"));

        assertThat(quantity(id)).isEqualTo(2);
        assertThat(keys(id)).containsExactly("key");
    }

    @Test
    void 대소문자가_다른_키는_다른_요청으로_담는다() {
        final long id = 1_610_000L;
        createCartAndProduct(id, 500);

        cartService.addCartItem(new AddCartItemCommand(id, id, 2, "key"));
        cartService.addCartItem(new AddCartItemCommand(id, id, 2, "KEY"));

        assertThat(quantity(id)).isEqualTo(4);
    }

    @Test
    void 처리한_키에_다른_수량을_보내면_거부하고_수량을_유지한다() {
        final long id = 1_620_000L;
        createCartAndProduct(id, 500);
        cartService.addCartItem(new AddCartItemCommand(id, id, 2, "key"));

        assertThatThrownBy(() -> cartService.addCartItem(new AddCartItemCommand(id, id, 3, "key"))).isInstanceOfSatisfying(
            CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));

        assertThat(quantity(id)).isEqualTo(2);
    }

    @Test
    void 담기에_실패하면_키도_롤백되어_같은_키로_다시_담을_수_있다() {
        final long id = 1_630_000L;
        createCartAndProduct(id, 1);

        assertThatThrownBy(() -> cartService.addCartItem(new AddCartItemCommand(id, id, 2, "key"))).isInstanceOfSatisfying(
            CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INSUFFICIENT_PRODUCT_STOCK));
        assertThat(keys(id)).isEmpty();

        jdbc.update("UPDATE products SET stock_quantity = 2 WHERE id = ?", id);
        jdbc.update("UPDATE product_inventory SET on_hand_quantity = 2 WHERE product_id = ?", id);
        cartService.addCartItem(new AddCartItemCommand(id, id, 2, "key"));

        assertThat(quantity(id)).isEqualTo(2);
        assertThat(keys(id)).containsExactly("key");
    }

    @Test
    void 같은_키가_동시에_도착하면_하나만_담고_충돌한_요청은_다시_보내면_성공한다() throws Exception {
        final long id = 1_640_000L;
        createCartAndProduct(id, 500);
        final AddCartItemCommand command = new AddCartItemCommand(id, id, 2, "key");
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger conflicts = new AtomicInteger();
        try (final ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final List<Future<?>> running = new ArrayList<>();
            for (int index = 0; index < 2; index++) {
                running.add(executor.submit(() -> {
                    try {
                        transaction().executeWithoutResult((final TransactionStatus status) -> {
                            assertThat(carts.findByUserId(id)).isPresent();
                            ready.countDown();
                            await(start);
                            cartService.addCartItem(command);
                        });
                    } catch (final OptimisticLockingFailureException conflict) {
                        conflicts.incrementAndGet();
                    }
                }));
            }
            try {
                await(ready);
            } finally {
                start.countDown();
            }
            for (final Future<?> task : running) {
                task.get(10, TimeUnit.SECONDS);
            }
        }
        assertThat(conflicts.get()).isEqualTo(1);
        assertThat(quantity(id)).isEqualTo(2);

        cartService.addCartItem(command);

        assertThat(quantity(id)).isEqualTo(2);
        assertThat(keys(id)).containsExactly("key");
    }

    @Test
    void 새_키를_저장할_때_같은_장바구니의_24시간_지난_키만_지운다() {
        final long id = 1_650_000L;
        final long otherId = 1_650_001L;
        createCartAndProduct(id, 500);
        createCartAndProduct(otherId, 500);
        createKey(id, "old", LocalDateTime.now().minusHours(25));
        createKey(id, "recent", LocalDateTime.now().minusHours(23));
        createKey(otherId, "old", LocalDateTime.now().minusHours(25));

        cartService.addCartItem(new AddCartItemCommand(id, id, 1, "new"));

        assertThat(keys(id)).containsExactlyInAnyOrder("recent", "new");
        assertThat(keys(otherId)).containsExactly("old");
    }

    @Test
    void 커밋_전인_담기가_다른_장바구니의_키_저장을_막지_않는다() {
        final long id = 1_660_000L;
        final long otherId = 1_660_001L;
        createCartAndProduct(id, 500);
        createCartAndProduct(otherId, 500);

        try (final ExecutorService executor = Executors.newSingleThreadExecutor()) {
            transaction().executeWithoutResult((final TransactionStatus status) -> {
                cartService.addCartItem(new AddCartItemCommand(id, id, 1, "key"));
                CompletableFuture.runAsync(() -> cartService.addCartItem(new AddCartItemCommand(otherId, otherId, 1, "key")), executor)
                    .orTimeout(10, TimeUnit.SECONDS).join();
            });
        }

        assertThat(keys(id)).containsExactly("key");
        assertThat(keys(otherId)).containsExactly("key");
    }

    private Integer quantity(final long cartId) {
        return jdbc.queryForObject("SELECT quantity FROM cart_item WHERE cart_id = ?", Integer.class, cartId);
    }

    private List<String> keys(final long cartId) {
        return jdbc.queryForList("SELECT request_key FROM cart_add_requests WHERE cart_id = ?", String.class, cartId);
    }

    private void createKey(final long cartId, final String key, final LocalDateTime createdAt) {
        requests.save(new CartAddRequest(cartId, key, cartId, 1, createdAt));
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private void createCartAndProduct(final long id, final int stock) {
        jdbc.update("INSERT INTO carts (id, user_id) VALUES (?, ?)", id, id);
        jdbc.update("""
            INSERT INTO books (id, title, author, publisher, category, published_at)
            VALUES (?, '도서', '작가', '출판사', '소설', '2026-01-01')
            """, id);
        jdbc.update("""
            INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price, stock_quantity)
            VALUES (?, ?, '상품', 20000, 18000, 10000, ?)
            """, id, id, stock);
        jdbc.update("INSERT INTO product_inventory (product_id, on_hand_quantity) VALUES (?, ?)", id, stock);
    }
}
