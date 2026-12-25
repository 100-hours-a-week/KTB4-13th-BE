package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

class RedisProductCouponTargetCacheTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RedisProductCouponTargetCache cache = new RedisProductCouponTargetCache(redis, JsonMapper.builder().build());

    @Test
    void 캐시_미스면_원본을_1분_동안_저장한다() {
        when(redis.opsForValue()).thenReturn(values);

        assertThat(cache.getCouponIds(20L, () -> Set.of(7L))).containsExactly(7L);

        verify(values).set("product-coupon-targets:20", "[7]", Duration.ofMinutes(1));
    }
}
