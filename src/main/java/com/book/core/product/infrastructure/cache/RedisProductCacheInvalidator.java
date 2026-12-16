package com.book.core.product.infrastructure.cache;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductCacheInvalidator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
class RedisProductCacheInvalidator implements ProductCacheInvalidator {
    private static final RedisScript<Long> BEGIN_INVALIDATION =
        RedisScript.of(new ClassPathResource("lua/product-cache-begin-invalidation.lua"), Long.class);
    private static final RedisScript<Long> FINISH_INVALIDATION =
        RedisScript.of(new ClassPathResource("lua/product-cache-finish-invalidation.lua"), Long.class);
    private final StringRedisTemplate redis;

    @Override
    public void beginInvalidation(final Long productId, final String token) {
        try {
            if (!Long.valueOf(1L).equals(redis.execute(BEGIN_INVALIDATION, invalidationKeys(productId), token))) {
                throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE);
            }
            // Redis blocks new local fills. Let every instance's previous stock entry expire before commit.
            Thread.sleep(RedisProductStockCache.LOCAL_STOCK_TTL_MILLIS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE, exception);
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 캐시 무효화를 시작하지 못했습니다. productId={}, cause={}", productId, cause);
            throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE, exception);
        }
    }

    @Override
    public void finishInvalidation(final Long productId, final String token) {
        try {
            redis.execute(FINISH_INVALIDATION, invalidationKeys(productId), token);
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 캐시 무효화를 끝내지 못했습니다. productId={}, cause={}", productId, cause);
        }
    }

    private List<String> invalidationKeys(final Long productId) {
        final String id = "{" + productId + "}";
        return List.of("product-cache-invalidators:" + id, "product-cache-generation:" + id, "product:" + id, "product-stock:" + id);
    }
}
