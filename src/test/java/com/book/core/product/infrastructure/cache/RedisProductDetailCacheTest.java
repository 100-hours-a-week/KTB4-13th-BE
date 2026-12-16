package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.product.application.result.ProductDetail;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import tools.jackson.databind.json.JsonMapper;

class RedisProductDetailCacheTest {
    private static final ProductDetail DETAIL = new ProductDetail(20L, "상품", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설", null,
        BigDecimal.TEN, BigDecimal.ONE);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisProductDetailCache cache = new RedisProductDetailCache(redis, JsonMapper.builder().build(),
        new ProductDetailCacheProperties(TimeUnit.DAYS.toMillis(1), TimeUnit.HOURS.toMillis(23)));

    @AfterEach
    void tearDown() {
        cache.stopRefreshExecutor();
    }

    @Test
    void 캐시_값을_읽지_못하면_키를_삭제하고_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
            .thenReturn(List.of("HIT", "{broken"));

        assertThat(cache.getDetail(20L, () -> Optional.of(DETAIL))).contains(DETAIL);

        verify(redis).delete("product:{20}");
    }

    @Test
    void 읽지_못한_키의_삭제에_실패해도_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
            .thenReturn(List.of("HIT", "{broken"));
        when(redis.delete("product:{20}")).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getDetail(20L, () -> Optional.of(DETAIL))).contains(DETAIL);
    }

    @Test
    void 형식이_손상된_캐시는_삭제하고_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any())).thenReturn(List.of("BROKEN", ""));

        assertThat(cache.getDetail(20L, () -> Optional.of(DETAIL))).contains(DETAIL);

        verify(redis).delete("product:{20}");
    }

    @Test
    void Redis_조회에_실패하면_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getDetail(20L, () -> Optional.of(DETAIL))).contains(DETAIL);
    }

    @Test
    void Redis_저장에_실패해도_원본을_반환하고_락을_해제한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
            .thenReturn(List.of("LOAD", "generation"));
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getDetail(20L, () -> Optional.of(DETAIL))).contains(DETAIL);

        verify(redis).execute(any(RedisScript.class), anyList(), any());
    }

    @Test
    void 예상하지_못한_상태가_오면_예외를_던진다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
            .thenReturn(List.of("UNKNOWN", ""));

        assertThatThrownBy(() -> cache.getDetail(20L, () -> Optional.of(DETAIL))).isInstanceOf(IllegalStateException.class)
            .hasMessage("예상치 못한 Lua 결과: UNKNOWN");
    }
}
