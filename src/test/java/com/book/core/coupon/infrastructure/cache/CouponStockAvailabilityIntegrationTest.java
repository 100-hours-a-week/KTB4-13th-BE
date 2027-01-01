package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.book.core.coupon.application.command.IssuanceRequested;
import com.book.core.coupon.application.port.CouponIssueQueuePort.Reservation;
import com.book.core.coupon.application.port.CouponStockPort.Availability;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Testcontainers
class CouponStockAvailabilityIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void 마지막_쿠폰을_접수하면_본인은_접수됨이고_다른_회원은_품절이다() {
        final SoldOutProperties properties = new SoldOutProperties(86400, 1000);
        final CouponStockAdapter stock = new CouponStockAdapter(redisTemplate, mock(LoadingCache.class), properties);
        final CouponIssueStreamAdapter queue = new CouponIssueStreamAdapter(redisTemplate, JsonMapper.builder().build(), properties);
        ReflectionTestUtils.setField(queue, "stream", "coupon:issues");

        assertThat(stock.availability(1L, 42L)).isEqualTo(Availability.SOLD_OUT);
        stock.initialize(1L, 1);
        assertThat(stock.availability(1L, 42L)).isEqualTo(Availability.AVAILABLE);

        assertThat(queue.reserve(new IssuanceRequested(1L, 42L, 1L))).isEqualTo(Reservation.ACCEPTED);
        assertThat(stock.availability(1L, 42L)).isEqualTo(Availability.RESERVED);
        assertThat(stock.availability(1L, 43L)).isEqualTo(Availability.SOLD_OUT);
    }
}
