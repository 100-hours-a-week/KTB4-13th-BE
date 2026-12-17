package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisProductCacheInvalidatorTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisProductCacheInvalidator invalidator = new RedisProductCacheInvalidator(redis);

    @Test
    void 상세_재고_세대_키와_인기순_목록_세대_키를_함께_지운다() {
        invalidator.invalidate(20L);

        verify(redis).delete(List.of("product:{20}", "product-stock:{20}", "product-cache-generation:{20}", "product-detail-lock:{20}"));
        verify(redis).delete(RedisProductPopularityListCache.GENERATION_KEY);
    }

    @Test
    void Redis_삭제에_실패하면_캐시_정리_불가_오류로_바꾼다() {
        when(redis.delete(anyCollection())).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThatThrownBy(() -> invalidator.invalidate(20L)).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_CACHE_UNAVAILABLE));
    }

    @Test
    void 인기순_목록_무효화는_인기순_세대_키를_지운다() {
        invalidator.invalidatePopularityList();

        verify(redis).delete(RedisProductPopularityListCache.GENERATION_KEY);
    }

    @Test
    void 인기순_목록_무효화_중_Redis_오류가_나도_예외를_전파하지_않는다() {
        when(redis.delete(RedisProductPopularityListCache.GENERATION_KEY)).thenThrow(new RedisConnectionFailureException("연결 실패"));

        invalidator.invalidatePopularityList();

        verify(redis).delete(RedisProductPopularityListCache.GENERATION_KEY);
    }
}
