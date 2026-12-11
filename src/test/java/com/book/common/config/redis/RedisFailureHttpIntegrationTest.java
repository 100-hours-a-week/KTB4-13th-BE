package com.book.common.config.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.book.core.auth.api.cookie.RefreshTokenCookieFactory;
import com.book.core.auth.application.port.TokenIssuer;
import com.book.core.auth.application.usecase.CreateLoginSessionUseCase;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.usecase.GetCouponIssuePolicyUseCase;
import com.book.core.user.application.port.UserRepositoryPort;
import com.book.core.user.domain.User;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Policy.FixedExpiration;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Redis 컨테이너를 일시정지·재개하며 기능별 장애 정책(ADR-0007)을 HTTP 응답으로 확인합니다. 매진 신호 로컬 캐시를 끄고 매 요청이 Redis 경계를 지나도록
 * 합니다. 주문 재고 Redis 락도 켜서 주문 생성이 락 경계를 지나도록 합니다.<br>
 * 브레이커는 컨텍스트에서 공유하므로 각 시나리오는 Redis를 재개하고 브레이커가 닫힐 때까지 기다린 뒤 끝냅니다.
 */
@SpringBootTest(properties = {"coupon.sold-out.fast-path-ttl-ms=0", "app.product.inventory.redis-lock.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "mysql-test"})
@Testcontainers
@Tag("integration")
class RedisFailureHttpIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.2");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private RedisCircuitBreaker redisCircuitBreaker;

    @Value("${spring.data.redis.timeout}")
    private Duration commandTimeout;

    /** 앞선 시나리오의 일시정지·재개 뒤에도 연결이 다시 맺어진 상태에서 시작하도록 기다립니다. */
    @BeforeEach
    void awaitRedisConnected() {
        await().atMost(Duration.ofSeconds(10)).ignoreExceptions().until(() -> redisTemplate.hasKey("redis-failure-test:warmup") != null);
    }

    @AfterEach
    void resumeRedis() {
        if (isRedisPaused()) {
            redis.getDockerClient().unpauseContainerCmd(redis.getContainerId()).exec();
        }
    }

    @Test
    void Redis가_멈추면_쿠폰_발급을_503으로_차단하고_브레이커가_열리면_즉시_응답하며_재개되면_다시_접수한다() throws Exception {
        final long couponId = 8_647_001L;
        insertActiveCoupon(couponId, 100);
        issue(1L, couponId).andExpect(status().isAccepted());

        pauseRedis();
        for (long userId = 2; userId <= 21; userId++) {
            expectCouponIssueUnavailable(userId, couponId);
        }
        assertThat(redisBreakerState("open")).isOne();

        final long startedAt = System.nanoTime();
        expectCouponIssueUnavailable(22L, couponId);
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(commandTimeout);

        resumeRedis();
        final long[] nextUserId = {23L};
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(500))
            .until(() -> issue(nextUserId[0]++, couponId).andReturn().getResponse().getStatus() == 202 && redisBreakerState("closed") == 1);
    }

    private void pauseRedis() {
        redis.getDockerClient().pauseContainerCmd(redis.getContainerId()).exec();
    }

    private boolean isRedisPaused() {
        return Boolean.TRUE.equals(redis.getDockerClient().inspectContainerCmd(redis.getContainerId()).exec().getState().getPaused());
    }

    private double redisBreakerState(final String state) {
        final Gauge gauge = meters.find("resilience4j.circuitbreaker.state").tags("name", "redis", "state", state).gauge();
        if (gauge == null) {
            return 0;
        }
        return gauge.value();
    }

    private void expectCouponIssueUnavailable(final long userId, final long couponId) throws Exception {
        issue(userId, couponId).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("COUPON_ISSUE_UNAVAILABLE"));
    }

    private ResultActions issue(final long userId, final long couponId) throws Exception {
        return mvc.perform(post("/api/v1/coupons/{couponId}/issue", couponId).header(HttpHeaders.AUTHORIZATION,
            "Bearer " + tokens.issue(userId).accessToken()));
    }

    private void insertActiveCoupon(final long couponId, final int quantity) {
        final LocalDateTime now = LocalDateTime.now();
        jdbc.update("""
            INSERT INTO coupon (id, name, type, discount, max_use_count, min_order_amount,
                                starts_at, expired_at, total_quantity, issued_quantity)
            VALUES (?, 'Redis 장애 테스트 쿠폰', 'FIXED_AMOUNT', 1000, 1, 0, ?, ?, ?, 0)
            """, couponId, now.minusDays(1), now.plusDays(1), quantity);
        redisTemplate.opsForValue().set("coupon:" + couponId + ":stock", Integer.toString(quantity));
    }

    @Test
    void 재고_락이_켜진_주문은_Redis가_멈춰도_락_없이_생성되고_재고를_넘는_주문은_여전히_실패한다() throws Exception {
        final long userId = 8_650_001L;
        final long productId = 8_650_101L;
        insertOrderableProduct(userId, productId, 1);
        final long bypassedBefore = inventoryLockAcquisitions("bypassed");

        pauseRedis();
        order(userId, productId).andExpect(status().isOk());
        order(userId, productId).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E8001"));

        assertThat(jdbc.queryForObject("SELECT reserved_quantity FROM product_inventory WHERE product_id = ?", Integer.class, productId))
            .isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE user_id = ?", Integer.class, userId)).isOne();
        assertThat(inventoryLockAcquisitions("bypassed") - bypassedBefore).isEqualTo(2);

        resumeRedis();
        awaitRedisBreakerClosed();
    }

    /** 앞선 장애로 브레이커가 열렸다면 Redis 호출로 시험 상태를 거쳐 닫힐 때까지 기다립니다. */
    private void awaitRedisBreakerClosed() {
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(500))
            .until(() -> redisBreakerState("closed") == 1 || probeRedisThroughBreaker());
    }

    private boolean probeRedisThroughBreaker() {
        redisCircuitBreaker.call(() -> redisTemplate.hasKey("redis-failure-test:probe"), () -> null);
        return false;
    }

    private long inventoryLockAcquisitions(final String result) {
        final Timer timer = meters.find("product.inventory.redis.lock.acquire").tags("result", result).timer();
        if (timer == null) {
            return 0;
        }
        return timer.count();
    }

    private ResultActions order(final long userId, final long productId) throws Exception {
        return mvc.perform(post("/api/v1/orders/checkout").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(userId).accessToken())
            .contentType(MediaType.APPLICATION_JSON).content("{\"items\":[{\"itemId\":" + productId + ",\"quantity\":1}]}"));
    }

    private void insertOrderableProduct(final long userId, final long productId, final int onHandQuantity) {
        jdbc.update("INSERT INTO users (id, nickname) VALUES (?, ?)", userId, "redis-failure" + userId);
        jdbc.update("INSERT INTO carts (user_id) VALUES (?)", userId);
        jdbc.update("""
            INSERT INTO books (id, title, author, publisher, category, published_at)
            VALUES (?, 'Redis 장애 테스트 책', '작가', '출판사', '소설', '2026-01-01')
            """, productId);
        jdbc.update("""
            INSERT INTO products (id, book_id, name, sale_price, discounted_price, cost_price)
            VALUES (?, ?, 'Redis 장애 테스트 상품', 20000, 18000, 10000)
            """, productId, productId);
        jdbc.update("INSERT INTO product_inventory (product_id, on_hand_quantity) VALUES (?, ?)", productId, onHandQuantity);
        jdbc.update("INSERT INTO cart_item (cart_id, product_id, quantity) SELECT id, ?, 1 FROM carts WHERE user_id = ?", productId,
            userId);
    }

    @Test
    void Redis가_멈추면_쿠폰_발급_정책을_DB에서_읽고_브레이커가_열리면_즉시_우회하며_재개되면_다시_캐시를_읽는다(
        @Autowired final GetCouponIssuePolicyUseCase issuePolicies
    ) {
        final long couponId = 8_649_001L;
        insertActiveCoupon(couponId, 100);
        assertThat(issuePolicies.execute(couponId).policy().soldOut()).isFalse();
        jdbc.update("UPDATE coupon SET issued_quantity = total_quantity WHERE id = ?", couponId);
        final double bypassedBefore = issuePolicyRedisBypassCount();

        pauseRedis();
        for (int call = 0; call < 20; call++) {
            expectSoldOutPolicyFromDatabase(issuePolicies.execute(couponId));
        }
        assertThat(redisBreakerState("open")).isOne();

        final long startedAt = System.nanoTime();
        expectSoldOutPolicyFromDatabase(issuePolicies.execute(couponId));
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(commandTimeout);
        assertThat(issuePolicyRedisBypassCount() - bypassedBefore).isEqualTo(21);

        resumeRedis();
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(500))
            .until(() -> issuePolicies.execute(couponId).stock() != Stock.UNKNOWN && redisBreakerState("closed") == 1);
    }

    private static void expectSoldOutPolicyFromDatabase(final CouponIssueState issueState) {
        assertThat(issueState.policy().soldOut()).isTrue();
        assertThat(issueState.stock()).isEqualTo(Stock.UNKNOWN);
    }

    private double issuePolicyRedisBypassCount() {
        final Counter counter = meters.find("coupon.issue_policy.redis_bypass").counter();
        if (counter == null) {
            return 0;
        }
        return counter.count();
    }

    @Test
    void Redis가_멈추면_토큰_재발급을_503으로_차단하고_브레이커가_열리면_즉시_응답하며_재개되면_다시_재발급한다(
        @Autowired final UserRepositoryPort users,
        @Autowired final CreateLoginSessionUseCase login
    ) throws Exception {
        final Long userId = users.save(User.create("Redis장애재발급")).id();

        pauseRedis();
        for (int attempt = 0; attempt < 40 && redisBreakerState("open") != 1; attempt++) {
            expectAuthSessionUnavailable(tokens.issue(userId).refreshToken());
        }
        assertThat(redisBreakerState("open")).isOne();

        // 재발급은 Redis 호출 전에 DB 잠금과 토큰 서명을 거치므로, 부하로 인한 흔들림을 걸러 가장 빠른 응답을 명령 타임아웃과 비교합니다.
        Duration fastest = commandTimeout.multipliedBy(10);
        for (int attempt = 0; attempt < 3; attempt++) {
            final String refreshToken = tokens.issue(userId).refreshToken();
            final long startedAt = System.nanoTime();
            expectAuthSessionUnavailable(refreshToken);
            final Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);
            if (elapsed.compareTo(fastest) < 0) {
                fastest = elapsed;
            }
        }
        assertThat(fastest).isLessThan(commandTimeout);

        resumeRedis();
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(500)).ignoreExceptions()
            .until(() -> reissue(login.execute(userId).refreshToken()).andReturn().getResponse().getStatus() == 200
                && redisBreakerState("closed") == 1);
    }

    private void expectAuthSessionUnavailable(final String refreshToken) throws Exception {
        reissue(refreshToken).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AUTH_SESSION_UNAVAILABLE"));
    }

    private ResultActions reissue(final String refreshToken) throws Exception {
        return mvc.perform(post("/api/v1/auth/reissue").cookie(new Cookie(RefreshTokenCookieFactory.COOKIE_NAME, refreshToken)));
    }

    /**
     * 이 클래스는 매진 신호 로컬 캐시를 끄고 돌므로, 이 시나리오에서만 캐시 TTL을 늘려 '매진 아님'이 캐시된 상태를 만듭니다.<br>
     * 캐시가 남아 있으면 매진 신호 조회는 Redis를 건너뛰므로, 503은 쿠폰 발급 접수 Adapter의 차단에서 나옵니다.
     */
    @Test
    void 매진_신호_로컬_캐시에_매진_아님이_남아_있으면_Redis가_멈춘_뒤_쿠폰_발급_접수에서_503으로_차단한다(
        @Autowired final LoadingCache<String, Boolean> couponSoldOutCache
    ) throws Exception {
        final long couponId = 8_647_002L;
        final String soldOutKey = "coupon:" + couponId + ":sold_out";
        insertActiveCoupon(couponId, 100);
        final FixedExpiration<String, Boolean> fastPathTtl = couponSoldOutCache.policy().expireAfterWrite().orElseThrow();
        final Duration originalTtl = fastPathTtl.getExpiresAfter();
        fastPathTtl.setExpiresAfter(Duration.ofMinutes(1));
        try {
            issue(1L, couponId).andExpect(status().isAccepted());
            assertThat(couponSoldOutCache.policy().getIfPresentQuietly(soldOutKey)).isFalse();

            pauseRedis();
            expectCouponIssueUnavailable(2L, couponId);

            assertThat(couponSoldOutCache.policy().getIfPresentQuietly(soldOutKey)).isFalse();
        } finally {
            fastPathTtl.setExpiresAfter(originalTtl);
            couponSoldOutCache.invalidate(soldOutKey);
        }

        resumeRedis();
        awaitRedisBreakerClosed();
    }
}
