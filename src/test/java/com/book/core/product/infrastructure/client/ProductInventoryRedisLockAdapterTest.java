package com.book.core.product.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

@SuppressWarnings("unchecked")
class ProductInventoryRedisLockAdapterTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ProductInventoryRedisLockAdapter adapter = new ProductInventoryRedisLockAdapter(redis, meters);

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 중간_해제_실패와_무관하게_입력을_바꾸지_않고_모든_락을_역순으로_해제한다(final boolean releaseFails) {
        final Map<Long, String> tokens = new LinkedHashMap<>();
        tokens.put(3L, "third");
        tokens.put(1L, "first");
        tokens.put(2L, "second");
        if (releaseFails) {
            doThrow(new RedisConnectionFailureException("offline")).when(redis)
                .execute(any(RedisScript.class), eq(List.of(key(1L))), eq("first"));
        }

        adapter.releaseAll(tokens);

        final InOrder order = inOrder(redis);
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(key(2L))), eq("second"));
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(key(1L))), eq("first"));
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(key(3L))), eq("third"));
        verify(redis, times(3)).execute(any(RedisScript.class), anyList(), anyString());
        assertThat(tokens.entrySet()).containsExactly(Map.entry(3L, "third"), Map.entry(1L, "first"), Map.entry(2L, "second"));
    }

    @Test
    void 빈_Map은_Redis를_호출하지_않는다() {
        adapter.releaseAll(Map.of());

        verifyNoInteractions(redis);
    }

    @Test
    void 일부_획득_후_Redis가_실패하면_획득한_락을_역순_정리하고_기존_오류를_반환한다() {
        final RedisConnectionFailureException failure = new RedisConnectionFailureException("offline");
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true, true).thenThrow(failure);

        assertThatThrownBy(() -> adapter.acquireAll(List.of(3L, 1L, 2L, 1L))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> {
                assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_INVENTORY_LOCK_UNAVAILABLE);
                assertThat(exception.getCause()).isSameAs(failure);
            });

        final ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<String> tokens = ArgumentCaptor.forClass(String.class);
        verify(values, times(3)).setIfAbsent(keys.capture(), tokens.capture(), eq(Duration.ofSeconds(30)));
        assertThat(keys.getAllValues()).containsExactly(key(1L), key(2L), key(3L));
        final InOrder releases = inOrder(redis);
        releases.verify(redis).execute(any(RedisScript.class), eq(List.of(key(2L))), eq(tokens.getAllValues().get(1)));
        releases.verify(redis).execute(any(RedisScript.class), eq(List.of(key(1L))), eq(tokens.getAllValues().get(0)));
        verify(redis, times(2)).execute(any(RedisScript.class), anyList(), anyString());
        assertThat(meters.get("product.inventory.redis.lock.acquire").tag("result", "unavailable").timer().count()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 획득이_제한시간을_넘기면_단일_락을_정리하고_시간초과를_반환한다(final boolean releaseFails) {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq(key(1L)), anyString(), eq(Duration.ofSeconds(30)))).thenAnswer((final InvocationOnMock invocation) -> {
            Thread.sleep(2_100);
            return true;
        });
        if (releaseFails) {
            doThrow(new RedisConnectionFailureException("offline")).when(redis)
                .execute(any(RedisScript.class), anyList(), anyString());
        }

        assertThatThrownBy(() -> adapter.acquireAll(List.of(1L))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_INVENTORY_LOCK_TIMEOUT));

        final ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(values).setIfAbsent(eq(key(1L)), token.capture(), eq(Duration.ofSeconds(30)));
        verify(redis, times(1)).execute(any(RedisScript.class), eq(List.of(key(1L))), eq(token.getValue()));
        assertThat(meters.get("product.inventory.redis.lock.acquire").tag("result", "timeout").timer().count()).isEqualTo(1);
    }

    private static String key(final Long productId) {
        return "product:inventory:lock:" + productId;
    }
}
