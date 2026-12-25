package com.book.core.product.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.common.config.redis.RedisCircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

class ProductInventoryRedisLockAdapterTest {
    private static final String FIRST_KEY = "product:inventory:lock:1";
    private static final String SECOND_KEY = "product:inventory:lock:2";

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(new SimpleMeterRegistry());
    private final ProductInventoryRedisLockAdapter adapter =
        new ProductInventoryRedisLockAdapter(redisTemplate, breaker, new SimpleMeterRegistry());

    @Test
    void 락_획득_응답이_타임아웃되면_Redis에_남았을_수_있는_락까지_해제하고_락_없이_진행한다() {
        @SuppressWarnings("unchecked")
        final ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq(FIRST_KEY), anyString(), any(Duration.class))).thenReturn(true);
        when(values.setIfAbsent(eq(SECOND_KEY), anyString(), any(Duration.class))).thenThrow(new QueryTimeoutException("timeout"));

        assertThat(adapter.acquireAll(List.of(2L, 1L))).isEmpty();

        assertThat(releasedToken(FIRST_KEY)).isEqualTo(requestedToken(values, FIRST_KEY));
        assertThat(releasedToken(SECOND_KEY)).isEqualTo(requestedToken(values, SECOND_KEY));
    }

    @Test
    void 브레이커가_열려_Redis를_호출하지_않았으면_해제도_시도하지_않는다() {
        for (int call = 0; call < 20; call++) {
            breaker.call(() -> {
                throw new QueryTimeoutException("timeout");
            }, () -> null);
        }

        assertThat(adapter.acquireAll(List.of(1L))).isEmpty();

        verifyNoInteractions(redisTemplate);
    }

    private static String requestedToken(final ValueOperations<String, String> values, final String key) {
        final ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(values).setIfAbsent(eq(key), token.capture(), any(Duration.class));
        return token.getValue();
    }

    private String releasedToken(final String key) {
        final ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(key)), token.capture());
        return token.getValue();
    }
}
