package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.github.benmanes.caffeine.cache.LoadingCache;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;

class CacheConfigTest {
    @Test
    void Caffeine_TTL이_0이면_다음_조회에서_Redis_매진_신호를_다시_읽는다() {
        final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        final LoadingCache<String, Boolean> cache = new CacheConfig().couponSoldOutCache(redisTemplate, new SoldOutProperties(86400, 0),
            new RedisCircuitBreaker(new SimpleMeterRegistry()));
        final String key = "coupon:10:sold_out";
        when(redisTemplate.hasKey(key)).thenReturn(false, true);

        assertThat(cache.get(key)).isFalse();
        assertThat(cache.get(key)).isTrue();
        verify(redisTemplate, times(2)).hasKey(key);
    }

    @Test
    void Redis를_쓸_수_없으면_원인_예외를_담아_쿠폰_발급을_차단한다() {
        final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        final LoadingCache<String, Boolean> cache = new CacheConfig().couponSoldOutCache(redisTemplate, new SoldOutProperties(86400, 0),
            new RedisCircuitBreaker(new SimpleMeterRegistry()));
        final String key = "coupon:11:sold_out";
        final QueryTimeoutException timeout = new QueryTimeoutException("timeout");
        when(redisTemplate.hasKey(key)).thenThrow(timeout);

        assertThatThrownBy(() -> cache.get(key)).isInstanceOfSatisfying(CoreException.class, (final CoreException exception) -> {
            assertThat(exception.errorCode()).isEqualTo(ErrorCode.COUPON_ISSUE_UNAVAILABLE);
            assertThat(exception.getCause()).isSameAs(timeout);
        });
    }
}
