package com.book.core.coupon.infrastructure.cache;

import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.listLuaScript;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.longLuaScript;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.runForLong;
import static com.book.core.coupon.infrastructure.cache.RedisLuaSupport.runForStrings;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.core.coupon.application.port.CouponCacheRepositoryPort;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.domain.CouponIssuePolicy;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 쿠폰 발급 정책을 Redis에 single-flight SWR로 캐시합니다.<br>
 * 캐시는 원본이 아니므로 Redis를 쓸 수 없으면 캐시를 건너뛰고 DB 로더로 우회합니다(ADR-0007).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CouponIssuePolicyCacheAdapter implements CouponCacheRepositoryPort {
    private static final int MAX_RETRIES = 50;
    private static final long WAIT_BACKOFF_MS = 20L;
    private static final long LOCK_TTL_MS = 3_000L;
    private static final List<String> REDIS_UNAVAILABLE = List.of("REDIS_UNAVAILABLE");

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CacheProperties cacheProperties;
    private final RedisCircuitBreaker redisCircuitBreaker;
    private final MeterRegistry meters;

    private final ExecutorService backgroundExecutor = Executors.newFixedThreadPool(4, (final Runnable runnable) -> {
        final Thread thread = new Thread(runnable, "coupon-cache-swr-refresh");
        thread.setDaemon(true);
        return thread;
    });

    @SuppressWarnings("rawtypes")
    private final RedisScript<List> lookupScript = listLuaScript("lua/cache-single-flight-swr.lua");
    private final RedisScript<Long> releaseLockScript = longLuaScript("lua/release-lock.lua");

    @Override
    public CouponIssueState getOrLoad(final Long couponId, final Supplier<CouponIssuePolicy> loader) {
        final String cacheKey = "coupon:" + couponId + ":issue-policy";
        return getOrLoad(couponId, cacheKey, cacheKey + ":lock", loader);
    }

    private CouponIssueState getOrLoad(
        final Long couponId,
        final String cacheKey,
        final String lockKey,
        final Supplier<CouponIssuePolicy> loader
    ) {
        final String token = UUID.randomUUID().toString();
        final String stockKey = "coupon:" + couponId + ":stock";
        for (int retry = 0; retry < MAX_RETRIES; retry++) {
            final long now = Instant.now().toEpochMilli();
            final List<String> result = redisCircuitBreaker.call(() -> runForStrings(redisTemplate, lookupScript,
                List.of(cacheKey, lockKey, stockKey), now, cacheProperties.freshMs(), token, LOCK_TTL_MS), () -> REDIS_UNAVAILABLE);
            if (result == REDIS_UNAVAILABLE) {
                return loadBypassingRedis(loader);
            }

            switch (result.getFirst()) {
                case "HIT" -> {
                    return cachedIssueState(result);
                }
                case "STALE_REFRESH" -> {
                    backgroundExecutor.execute(() -> {
                        try {
                            fillCache(couponId, cacheKey, lockKey, token, loader);
                        } catch (final Exception exception) {
                            log.atWarn().addKeyValue("couponId", couponId).addKeyValue("cause", exception.getMessage())
                                .log("[COUPON] 발급 정책 캐시의 SWR 백그라운드 갱신에 실패했습니다. couponId={}, cause={}", couponId, exception.getMessage());
                        }
                    });
                    return cachedIssueState(result);
                }
                case "LOAD" -> {
                    return new CouponIssueState(fillCache(couponId, cacheKey, lockKey, token, loader), Stock.UNKNOWN);
                }
                case "WAIT" -> waitBackoff();
                default -> throw new IllegalStateException("예상치 못한 Lua 결과: " + result.getFirst());
            }
        }
        throw new IllegalStateException("쿠폰 캐시 채우기 timeout (key=" + cacheKey + ")");
    }

    /**
     * Redis를 쓸 수 없으면 캐시를 건너뛰고 DB 값을 반환합니다. 재고 상태는 Redis에서 확인하지 못했으므로 알 수 없음으로 넘깁니다.
     */
    private CouponIssueState loadBypassingRedis(final Supplier<CouponIssuePolicy> loader) {
        meters.counter("coupon.issue_policy.redis_bypass").increment();
        return new CouponIssueState(loader.get(), Stock.UNKNOWN);
    }

    private CouponIssueState cachedIssueState(final List<String> result) {
        return new CouponIssueState(objectMapper.readValue(result.get(1), CouponIssuePolicy.class), Stock.valueOf(result.get(2)));
    }

    /**
     * 캐시를 채우고 락을 해제합니다.<br>
     * 로딩과 락 해제가 모두 실패하면 로딩 예외를 보존합니다.<br>
     * Redis를 쓸 수 없으면 읽은 정책만 반환하고, 저장에 실패했다면 락 해제로 다시 기다리지 않고 락 TTL에 맡깁니다.
     */
    private CouponIssuePolicy fillCache(
        final Long couponId,
        final String cacheKey,
        final String lockKey,
        final String token,
        final Supplier<CouponIssuePolicy> loader
    ) {
        boolean cacheFilled = false;
        boolean redisAvailable = true;
        try {
            final CouponIssuePolicy policy = loader.get();
            final Map<String, String> cacheValue =
                Map.of("value", objectMapper.writeValueAsString(policy), "fetchedAtMs", String.valueOf(Instant.now().toEpochMilli()));
            redisAvailable = redisCircuitBreaker.call(() -> {
                redisTemplate.<String, String>opsForHash().putAll(cacheKey, cacheValue);
                redisTemplate.expire(cacheKey, Duration.ofMillis(cacheProperties.ttlMs()));
                return true;
            }, () -> false);
            cacheFilled = true;
            return policy;
        } finally {
            if (redisAvailable) {
                releaseLock(couponId, lockKey, token, cacheFilled);
            }
        }
    }

    private void releaseLock(final Long couponId, final String lockKey, final String token, final boolean cacheFilled) {
        try {
            redisCircuitBreaker.call(() -> runForLong(redisTemplate, releaseLockScript, List.of(lockKey), token), () -> {
                log.atWarn().addKeyValue("couponId", couponId)
                    .log("[COUPON] Redis를 쓸 수 없어 발급 정책 캐시의 락 해제를 TTL에 맡깁니다. couponId={}", couponId);
                return 0L;
            });
        } catch (final RuntimeException exception) {
            if (cacheFilled) {
                throw exception;
            }
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("couponId", couponId).addKeyValue("cause", cause)
                .log("[COUPON] 발급 정책 캐시의 락 해제에 실패했습니다. couponId={}, cause={}", couponId, cause);
        }
    }

    /**
     * 애플리케이션 종료 시 레디스 락을 해제하지 않으면 다른 인스턴스에서 캐시 갱신이 불가능해질 수 있으므로<br>
     * 백그라운드 갱신 스레드풀을 종료하여 락 해제를 시도합니다.
     */
    @PreDestroy
    void stopRefreshExecutor() {
        backgroundExecutor.shutdown();
    }

    /**
     * 캐시 조회 시 다른 스레드가 갱신 중이면 일정 시간 대기 후 재시도합니다.
     */
    private void waitBackoff() {
        try {
            Thread.sleep(WAIT_BACKOFF_MS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
