package com.book.core.product.infrastructure.cache;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductCacheInvalidator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
class RedisProductCacheInvalidator implements ProductCacheInvalidator {
    private final StringRedisTemplate redis;

    @Override
    public void invalidate(final Long productId) {
        final String id = "{" + productId + "}";
        try {
            // 세대 키와 상세 락 키를 함께 지워 삭제 전에 시작한 요청의 저장과 후속 조회 대기를 막습니다.
            redis.delete(List.of("product:" + id, "product-stock:" + id, "product-cache-generation:" + id, "product-detail-lock:" + id));
            redis.delete(RedisProductPopularityListCache.GENERATION_KEY);
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 캐시 삭제에 실패했습니다. productId={}, cause={}", productId, cause);
            throw new CoreException(ErrorCode.PRODUCT_CACHE_UNAVAILABLE, exception);
        }
    }

    @Override
    public void invalidatePopularityList() {
        try {
            redis.delete(RedisProductPopularityListCache.GENERATION_KEY);
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("cause", cause)
                .log("[PRODUCT] 인기순 상품 목록 캐시 무효화에 실패했습니다. cause={}", cause);
        }
    }
}
