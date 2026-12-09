package com.book.core.coupon.infrastructure.cache;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({CacheProperties.class, SoldOutProperties.class})
public class CacheConfig {
    private static final long MAX_TRACKED_COUPONS = 1_000L;

    /**
     * 로컬 캐시가 비었을 때만 Redis를 읽도록 브레이커를 로더 안에 둡니다.<br>
     * Redis를 쓸 수 없으면 매진 여부를 판단하지 못하므로 쿠폰 발급을 차단합니다. 예외는 캐시에 남지 않습니다.
     */
    @Bean
    LoadingCache<String, Boolean> couponSoldOutCache(
        final StringRedisTemplate redisTemplate,
        final SoldOutProperties soldOutProperties,
        final RedisCircuitBreaker redisCircuitBreaker
    ) {
        return Caffeine.newBuilder().expireAfterWrite(Duration.ofMillis(soldOutProperties.fastPathTtlMs())).maximumSize(MAX_TRACKED_COUPONS)
            .build((final String key) -> redisCircuitBreaker.call(() -> Boolean.TRUE.equals(redisTemplate.hasKey(key)),
                (final RuntimeException cause) -> {
                    throw new CoreException(ErrorCode.COUPON_ISSUE_UNAVAILABLE, cause);
                }));
    }
}
