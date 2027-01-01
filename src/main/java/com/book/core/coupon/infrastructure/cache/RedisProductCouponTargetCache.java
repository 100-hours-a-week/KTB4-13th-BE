package com.book.core.coupon.infrastructure.cache;

import com.book.core.coupon.application.port.ProductCouponTargetCache;
import java.time.Duration;
import java.util.Collection;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@Slf4j
class RedisProductCouponTargetCache implements ProductCouponTargetCache {
    private static final String KEY_PREFIX = "product-coupon-targets:";
    private static final Duration TTL = Duration.ofMinutes(1);
    private static final TypeReference<Set<Long>> COUPON_IDS = new TypeReference<>() {};

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    @Override
    public Set<Long> getCouponIds(final Long productId, final Supplier<Set<Long>> loader) {
        final String key = KEY_PREFIX + productId;
        try {
            final String value = redis.opsForValue().get(key);
            if (value != null) {
                final Set<Long> cached = mapper.readValue(value, COUPON_IDS);
                if (cached != null && !cached.contains(null)) {
                    return Set.copyOf(cached);
                }
            }
        } catch (final JacksonException | DataAccessException exception) {
            log.warn("[COUPON] 상품 쿠폰 대상 캐시를 읽지 못했습니다. productId={}, cause={}", productId,
                exception.getClass().getSimpleName());
        }

        final Set<Long> couponIds = loader.get();
        try {
            redis.opsForValue().set(key, mapper.writeValueAsString(couponIds), TTL);
        } catch (final JacksonException | DataAccessException exception) {
            log.warn("[COUPON] 상품 쿠폰 대상 캐시를 저장하지 못했습니다. productId={}, cause={}", productId,
                exception.getClass().getSimpleName());
        }
        return couponIds;
    }

    @Override
    public void invalidate(final Collection<Long> productIds) {
        if (productIds.isEmpty()) {
            return;
        }
        try {
            redis.unlink(productIds.stream().map((final Long productId) -> KEY_PREFIX + productId).toList());
        } catch (final DataAccessException exception) {
            log.warn("[COUPON] 상품 쿠폰 대상 캐시를 무효화하지 못했습니다. products={}, cause={}", productIds.size(),
                exception.getClass().getSimpleName());
        }
    }
}
