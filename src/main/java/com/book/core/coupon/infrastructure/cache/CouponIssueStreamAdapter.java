package com.book.core.coupon.infrastructure.cache;

import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.longLuaScript;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.runForLong;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.application.command.IssuanceRequested;
import com.book.core.coupon.application.port.CouponIssueQueuePort;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class CouponIssueStreamAdapter implements CouponIssueQueuePort {
    // shortcut: 접수 기록을 자동 삭제하지 않습니다. 운영 트래픽에서는 처리 완료 기준 보존 정책이 필요합니다.
    private final RedisScript<Long> reserveScript = longLuaScript("lua/reserve-coupon-issue.lua");
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final SoldOutProperties soldOutProperties;
    private final RedisCircuitBreaker redisCircuitBreaker;

    @Value("${coupon.issuance.stream}")
    private String stream;

    @Override
    public Reservation reserve(final IssuanceRequested issue) {
        final String prefix = "coupon:" + issue.couponId() + ":";
        final List<String> keys = List.of(prefix + "stock", prefix + "sold_out", prefix + "reservations", stream);
        final String payload = objectMapper.writeValueAsString(issue);
        final long result = redisCircuitBreaker.call(
            () -> runForLong(redis, reserveScript, keys, issue.userId(), soldOutProperties.ttlSeconds(), payload),
            (final RuntimeException cause) -> {
                throw new CoreException(ErrorCode.COUPON_ISSUE_UNAVAILABLE, cause);
            });
        return switch ((int) result) {
            case 1 -> Reservation.ACCEPTED;
            case 0 -> Reservation.SOLD_OUT;
            case -1 -> Reservation.DUPLICATE;
            default -> Reservation.FAILED;
        };
    }
}
