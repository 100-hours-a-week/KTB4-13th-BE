package com.book.core.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.config.time.TimeConfig;
import com.book.core.coupon.application.command.CreateCouponCommand;
import com.book.core.coupon.application.port.CouponCacheRepositoryPort;
import com.book.core.coupon.application.port.CouponStockPort;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.service.CouponService;
import com.book.core.coupon.domain.CouponIssuePolicy;
import com.book.core.coupon.domain.enums.CouponType;
import com.book.core.notification.application.result.PriceAlertJob;
import com.book.core.notification.application.service.PriceAlertService;
import com.book.core.notification.application.usecase.PriceAlertJobUseCase;
import com.book.core.product.application.port.ProductViewRepositoryPort;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest(properties = "app.price-alert.enabled=false")
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
@Tag("mysql-migration")
class CouponPriceAlertMySqlIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PriceAlertService alerts;
    @Autowired
    private PriceAlertJobUseCase jobs;
    @Autowired
    private CouponService coupons;
    @MockitoBean
    private CouponStockPort stock;
    @MockitoBean
    private CouponCacheRepositoryPort cache;
    @Autowired
    private ProductViewRepositoryPort views;

    @Test
    void 실패_횟수와_최종_실패를_저장하고_운영자가_실패_건만_재개할_수_있다() {
        final LocalDateTime now = LocalDateTime.now(TimeConfig.SERVICE_ZONE).withNano(0);
        jdbc.update("""
            insert into price_alert_jobs(starts_at,user_id,product_id,next_attempt_at)
            values (?,801,801,?)
            """, now, now);
        final long id = jdbc.queryForObject("select id from price_alert_jobs where user_id=801", Long.class);
        for (final int failures : List.of(0, 1, 2, 3)) {
            final PriceAlertJob job = new PriceAlertJob(id, now, 801L, 801L, failures);
            assertThat(jobs.fail(job, now)).isPresent();
            assertThat(jobs.fail(job, now)).isEmpty();
            if (failures < 3) {
                final long delay = List.of(10L, 60L, 300L).get(failures);
                assertThat(jobs.due(now.plusSeconds(delay - 1))).extracting(PriceAlertJob::id).doesNotContain(id);
                assertThat(jobs.due(now.plusSeconds(delay))).extracting(PriceAlertJob::id).contains(id);
            }
        }
        assertThat(jdbc.update("""
            update price_alert_jobs set state='PENDING', failures=0, next_attempt_at=starts_at
            where id=? and state='FAILED'
            """, id)).isOne();
        alerts.dispatch();
        assertThat(jdbc.queryForObject("select state from price_alert_jobs where id=?", String.class, id)).isEqualTo("SKIPPED");
        jdbc.update("delete from price_alert_jobs where id=?", id);
    }

    @Test
    void 페이지_사이에_상품이_품절돼도_그_상품의_남은_회원과_다음_상품의_회원을_모두_등록한다() {
        final LocalDateTime now = LocalDateTime.now(TimeConfig.SERVICE_ZONE).withNano(0);
        jdbc.update("insert into users(id,nickname) values (900,'user900')");
        for (final long id : List.of(901L, 902L)) {
            jdbc.update("""
                insert into books(id,title,author,publisher,category,published_at)
                values (?,'book','author','publisher','novel','2025-01-01')
                """, id);
            jdbc.update("""
                insert into products(id,book_id,name,sale_price,discounted_price,cost_price)
                values (?,?,'도서',20000,18000,10000)
                """, id, id);
            jdbc.update("insert into product_inventory(product_id,on_hand_quantity,reserved_quantity) values (?,10,0)", id);
        }
        for (long userId = 1000; userId <= 1100; userId++) {
            jdbc.update("insert into users(id,nickname) values (?,?)", userId, "user" + userId);
            jdbc.update("insert into user_library_books(user_id,book_id,added_at) values (?,901,?)", userId, now);
        }
        jdbc.update("insert into user_library_books(user_id,book_id,added_at) values (900,902,?)", now);
        coupons.createCoupon(new CreateCouponCommand("두 상품", CouponType.FIXED_AMOUNT, BigDecimal.valueOf(1000), 1L, BigDecimal.ZERO,
            null, 10, now.minusMinutes(1), now.plusDays(1), List.of(901L, 902L), List.of()));

        assertThat(jobs.discoverPage(now)).isTrue();
        jdbc.update("update product_inventory set on_hand_quantity=0 where product_id=901");
        for (int page = 0; page < 5; page++) {
            jobs.discoverPage(now);
        }

        assertThat(jdbc.queryForList("select user_id from price_alert_jobs where product_id=902", Long.class)).containsExactly(900L);
        assertThat(jdbc.queryForObject("select count(*) from price_alert_jobs where product_id=901", Integer.class)).isEqualTo(101);
        jdbc.update("delete from price_alert_jobs where product_id in (901,902)");
    }

    @Test
    void 조회_기록은_최근_30일만_포함하고_중복_관심과_동시_쿠폰은_하나로_합친다() {
        final LocalDateTime start = LocalDateTime.now(TimeConfig.SERVICE_ZONE).withNano(0).minusMinutes(1);
        jdbc.update("""
            insert into users(id,nickname) values
                (701,'user701'),(702,'user702'),(703,'user703'),(704,'user704'),(705,'user705'),(706,'user706'),
                (707,'user707'),(708,'user708')
            """);
        jdbc.update("""
            insert into books(id,title,author,publisher,category,published_at)
            values (701,'book','author','publisher','novel','2025-01-01')
            """);
        jdbc.update("""
            insert into products(id,book_id,name,sale_price,discounted_price,cost_price)
            values (701,701,'도서',20000,18000,10000)
            """);
        jdbc.update("insert into product_inventory(product_id,on_hand_quantity,reserved_quantity) values (701,10,0)");
        jdbc.update("insert into book_category(id,name,path) values (701,'소설','701')");
        jdbc.update("insert into product_category(product_id,category_id) values (701,701)");
        jdbc.update("insert into carts(id,user_id) values (701,701)");
        jdbc.update("insert into cart_item(cart_id,product_id,quantity) values (701,701,1)");
        jdbc.update("insert into user_library_books(user_id,book_id,added_at) values (701,701,?),(703,701,?)", start, start);
        jdbc.update("insert into user_library_books(user_id,book_id,added_at,deleted_at) values (708,701,?,?)", start, start);
        views.record(701L, 701L, start);
        views.record(702L, 701L, start.minusDays(30));
        views.record(702L, 701L, start.minusDays(31));
        views.record(702L, 701L, start.minusDays(30).minusSeconds(1));
        views.record(704L, 701L, start.minusDays(30).minusSeconds(1));
        views.record(705L, 701L, start.minusMinutes(1));
        views.record(706L, 701L, start.minusDays(1));
        views.record(707L, 701L, start.minusSeconds(1));
        views.record(707L, 701L, start.plusSeconds(10));
        assertThatThrownBy(() -> coupons.createCoupon(new CreateCouponCommand("잘못된 대상",
            CouponType.FIXED_AMOUNT, BigDecimal.ONE, 1L, BigDecimal.ZERO, null, 1, start, start.plusDays(1),
            List.of(999999L), List.of()))).isInstanceOf(CoreException.class);
        assertThat(jdbc.queryForObject("select count(*) from coupon where name='잘못된 대상'", Integer.class)).isZero();
        for (final long id : List.of(701L, 702L)) {
            coupons.createCoupon(new CreateCouponCommand("할인" + id, CouponType.FIXED_AMOUNT, BigDecimal.valueOf((id - 700) * 1000),
                1L, BigDecimal.ZERO, null, 10, start, start.plusDays(1), List.of(701L, 701L), List.of(701L, 701L)));
        }
        coupons.createCoupon(new CreateCouponCommand("예정", CouponType.FIXED_AMOUNT, BigDecimal.valueOf(4000),
            1L, BigDecimal.ZERO, null, 10, start.plusHours(1), start.plusDays(1), List.of(701L), List.of()));
        when(cache.getOrLoad(anyLong(), any())).thenAnswer((final InvocationOnMock invocation) -> new CouponIssueState(
            invocation.<Supplier<CouponIssuePolicy>>getArgument(1).get(), CouponIssueState.Stock.AVAILABLE));
        when(stock.availability(anyLong(), anyLong())).thenReturn(CouponStockPort.Availability.AVAILABLE);
        jdbc.execute("ALTER TABLE notifications ADD CONSTRAINT fail_one CHECK (user_id <> 702)");
        alerts.discover();
        alerts.dispatch();
        assertThat(jdbc.queryForObject("select count(*) from price_alert_jobs", Long.class)).isEqualTo(6);
        assertThat(jdbc.queryForList("select user_id from notifications order by user_id", Long.class))
            .containsExactly(701L, 703L, 705L, 706L, 707L);
        assertThat(jdbc.queryForObject("select state from price_alert_jobs where user_id=702", String.class)).isEqualTo("PENDING");
        jdbc.execute("ALTER TABLE notifications DROP CHECK fail_one");
        jdbc.update("update price_alert_jobs set next_attempt_at=? where user_id=702", start);
        alerts.discover();
        alerts.dispatch();
        assertThat(jdbc.queryForList("select user_id from notifications order by user_id", Long.class))
            .containsExactly(701L, 702L, 703L, 705L, 706L, 707L);
        assertThat(jdbc.queryForObject("select body from notifications where user_id=701", String.class))
            .contains("도서", "18000", "16000", "할인702");
    }
}
