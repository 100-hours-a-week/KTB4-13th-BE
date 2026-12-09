package com.book.common.config.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;

class RedisCircuitBreakerTest {
    private static final int MINIMUM_CALLS = 20;

    private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(new SimpleMeterRegistry());

    @Test
    void Redis_연결과_타임아웃_실패는_대체_처리로_넘기고_다른_예외는_전파한다() {
        assertThat(breaker.call(() -> {
            throw new QueryTimeoutException("timeout");
        }, () -> "unavailable")).isEqualTo("unavailable");
        assertThat(breaker.call(() -> {
            throw new RedisConnectionFailureException("refused");
        }, () -> "unavailable")).isEqualTo("unavailable");
        assertThatThrownBy(() -> breaker.call(() -> {
            throw new RedisSystemException("script error", null);
        }, () -> "unavailable")).isInstanceOf(RedisSystemException.class);
    }

    @Test
    void 연결과_타임아웃_실패가_쌓이면_Redis를_호출하지_않는다() {
        for (int call = 0; call < MINIMUM_CALLS; call++) {
            breaker.call(() -> {
                throw new QueryTimeoutException("timeout");
            }, () -> -1L);
        }
        final AtomicInteger redisCalls = new AtomicInteger();

        assertThat(breaker.call(() -> (long) redisCalls.incrementAndGet(), () -> -1L)).isEqualTo(-1L);
        assertThat(redisCalls).hasValue(0);
    }

    @Test
    void 업무_결과와_다른_예외는_실패로_세지_않는다() {
        for (int call = 0; call < MINIMUM_CALLS; call++) {
            assertThat(breaker.call(() -> 0L, () -> -99L)).isZero();
            assertThatThrownBy(() -> breaker.call(() -> {
                throw new RedisSystemException("script error", null);
            }, () -> -99L)).isInstanceOf(RedisSystemException.class);
        }
        final AtomicInteger redisCalls = new AtomicInteger();

        assertThat(breaker.call(() -> (long) redisCalls.incrementAndGet(), () -> -99L)).isOne();
        assertThat(redisCalls).hasValue(1);
    }

    @Test
    void 대체_처리는_Redis_원인_예외를_받고_브레이커가_열린_뒤에는_호출_거절_예외를_받는다() {
        final QueryTimeoutException timeout = new QueryTimeoutException("timeout");
        final RuntimeException failedCause = breaker.call(() -> {
            throw timeout;
        }, (final RuntimeException cause) -> cause);
        assertThat(failedCause).isSameAs(timeout);

        for (int call = 1; call < MINIMUM_CALLS; call++) {
            breaker.call(() -> {
                throw new QueryTimeoutException("timeout");
            }, () -> -1L);
        }
        final RuntimeException rejectedCause = breaker.call(() -> new IllegalStateException("Redis를 호출하면 안 됩니다."),
            (final RuntimeException cause) -> cause);
        assertThat(rejectedCause).isInstanceOf(CallNotPermittedException.class);
    }
}
