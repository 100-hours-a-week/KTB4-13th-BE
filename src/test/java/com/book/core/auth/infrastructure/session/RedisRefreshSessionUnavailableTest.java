package com.book.core.auth.infrastructure.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.common.exception.BusinessException;
import com.book.common.exception.ErrorCode;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisRefreshSessionUnavailableTest {
    private static final String KEY = "auth:refresh-session:v1:{1}";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(new SimpleMeterRegistry());
    private final RedisRefreshSessionRepositoryAdapter adapter =
        new RedisRefreshSessionRepositoryAdapter(redis, new SimpleMeterRegistry(), breaker);

    @Test
    void Redis_타임아웃으로_차단하면_원인_예외를_담는다() {
        final QueryTimeoutException timeout = new QueryTimeoutException("timeout");
        when(redis.delete(KEY)).thenThrow(timeout);

        assertThatThrownBy(() -> adapter.revoke(1L)).isInstanceOfSatisfying(BusinessException.class,
            (final BusinessException exception) -> {
                assertThat(exception.errorCode()).isEqualTo(ErrorCode.AUTH_SESSION_UNAVAILABLE);
                assertThat(exception.getCause()).isSameAs(timeout);
            });
    }

    @Test
    void 브레이커가_열려_차단하면_호출_거절_예외를_원인으로_담는다() {
        for (int call = 0; call < 20; call++) {
            breaker.call(() -> {
                throw new QueryTimeoutException("timeout");
            }, () -> null);
        }

        assertThatThrownBy(() -> adapter.revoke(1L)).isInstanceOfSatisfying(BusinessException.class,
            (final BusinessException exception) -> {
                assertThat(exception.errorCode()).isEqualTo(ErrorCode.AUTH_SESSION_UNAVAILABLE);
                assertThat(exception.getCause()).isInstanceOf(CallNotPermittedException.class);
            });
    }
}
