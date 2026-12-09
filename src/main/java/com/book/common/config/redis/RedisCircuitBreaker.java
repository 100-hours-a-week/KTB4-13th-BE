package com.book.common.config.redis;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.stereotype.Component;

/**
 * Redis 인스턴스 하나를 모든 Redis Adapter가 함께 보호하는 서킷 브레이커입니다(ADR-0007).<br>
 * 연결·타임아웃 예외만 실패로 세고, Lua 결과처럼 값으로 돌아온 업무 결과는 성공으로 셉니다.<br>
 * 브레이커가 열려 있거나 Redis를 쓸 수 없으면 호출한 Adapter가 넘긴 차단·우회 처리를 실행합니다.
 */
@Component
public class RedisCircuitBreaker {
    private final CircuitBreaker circuitBreaker;

    public RedisCircuitBreaker(final MeterRegistry meterRegistry) {
        final CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
            .slidingWindow(50, 20, SlidingWindowType.COUNT_BASED).failureRateThreshold(50)
            .slowCallDurationThreshold(Duration.ofMillis(200)).slowCallRateThreshold(80)
            .waitDurationInOpenState(Duration.ofSeconds(10)).permittedNumberOfCallsInHalfOpenState(5)
            .recordException(RedisCircuitBreaker::isRedisUnavailable).build());
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meterRegistry);
        this.circuitBreaker = registry.circuitBreaker("redis");
    }

    /**
     * Redis 호출을 브레이커로 감쌉니다. 브레이커가 열려 있거나 Redis 연결·타임아웃으로 실패하면 {@code whenUnavailable} 결과를 반환합니다.<br>
     * 차단하는 Adapter는 {@code whenUnavailable}에서 {@code CoreException}을 던집니다. 그 밖의 예외는 그대로 전파합니다.
     */
    public <T> T call(final Supplier<T> redisCall, final Supplier<T> whenUnavailable) {
        return call(redisCall, (final RuntimeException cause) -> whenUnavailable.get());
    }

    /**
     * {@link #call(Supplier, Supplier)}와 같고, 대체 처리에 원인 예외를 넘깁니다.<br>
     * 원인은 Redis 연결·타임아웃 예외이거나, 브레이커가 열려 호출하지 않았다면 {@link CallNotPermittedException}입니다.
     */
    public <T> T call(final Supplier<T> redisCall, final Function<RuntimeException, T> whenUnavailable) {
        try {
            return circuitBreaker.executeSupplier(redisCall);
        } catch (final RuntimeException exception) {
            if (exception instanceof CallNotPermittedException || isRedisUnavailable(exception)) {
                return whenUnavailable.apply(exception);
            }
            throw exception;
        }
    }

    private static boolean isRedisUnavailable(final Throwable exception) {
        return exception instanceof RedisConnectionFailureException || exception instanceof QueryTimeoutException;
    }
}
