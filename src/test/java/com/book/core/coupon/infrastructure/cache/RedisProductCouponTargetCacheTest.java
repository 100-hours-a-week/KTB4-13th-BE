package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

class RedisProductCouponTargetCacheTest {
    private static final String KEY = "product-coupon-targets:20";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RedisProductCouponTargetCache cache = new RedisProductCouponTargetCache(redis, JsonMapper.builder().build());

    @Test
    void 캐시_미스면_원본을_1분_동안_저장한다() {
        when(redis.opsForValue()).thenReturn(values);

        assertThat(cache.getCouponIds(20L, () -> Set.of(7L))).containsExactly(7L);

        verify(values).set(KEY, "[7]", Duration.ofMinutes(1));
    }

    @Test
    void 캐시에_저장된_쿠폰_ID가_있으면_원본을_조회하지_않는다() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(KEY)).thenReturn("[7,8]");

        assertThat(cache.getCouponIds(20L, () -> {
            throw new AssertionError("원본을 조회하면 안 됩니다.");
        })).containsExactlyInAnyOrder(7L, 8L);

        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void 캐시에_저장된_빈_목록도_원본을_조회하지_않는다() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(KEY)).thenReturn("[]");

        assertThat(cache.getCouponIds(20L, () -> {
            throw new AssertionError("원본을 조회하면 안 됩니다.");
        })).isEmpty();
    }

    @Test
    void 캐시를_읽지_못하면_원본을_반환한다() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(KEY)).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getCouponIds(20L, () -> Set.of(7L))).containsExactly(7L);
    }

    @Test
    void 캐시에_저장하지_못해도_원본을_반환한다() {
        when(redis.opsForValue()).thenReturn(values);
        doThrow(new RedisConnectionFailureException("연결 실패")).when(values).set(KEY, "[7]", Duration.ofMinutes(1));

        assertThat(cache.getCouponIds(20L, () -> Set.of(7L))).containsExactly(7L);
        verify(values).set(KEY, "[7]", Duration.ofMinutes(1));
    }

    @Test
    void 상품별_캐시를_지우고_Redis_오류는_등록을_실패시키지_않는다() {
        cache.invalidate(List.of(20L, 21L));
        verify(redis).unlink(List.of(KEY, "product-coupon-targets:21"));

        when(redis.unlink(List.of(KEY))).thenThrow(new RedisConnectionFailureException("연결 실패"));
        assertThatCode(() -> cache.invalidate(List.of(20L))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[7,null]", "null", "[7", "{}"})
    void 캐시_값이_손상되면_원본으로_다시_저장한다(final String damaged) {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(KEY)).thenReturn(damaged);

        assertThat(cache.getCouponIds(20L, () -> Set.of(9L))).containsExactly(9L);

        verify(values).set(KEY, "[9]", Duration.ofMinutes(1));
    }
}
