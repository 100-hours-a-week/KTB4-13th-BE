package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.book.core.product.application.result.ProductDetail;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import tools.jackson.databind.json.JsonMapper;

class RedisProductDisplayCacheTest {
    private static final ProductDetail DETAIL = new ProductDetail(20L, "상품", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설", null,
        BigDecimal.TEN, BigDecimal.ONE);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisProductDisplayCache cache = new RedisProductDisplayCache(redis, JsonMapper.builder().build());

    @Test
    void 캐시_값을_읽지_못하면_키를_삭제하고_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any())).thenReturn("H{broken");

        assertThat(cache.getDetail(20L, () -> DETAIL)).isEqualTo(DETAIL);

        verify(redis).delete("product:{20}");
    }

    @Test
    void 읽지_못한_키의_삭제에_실패해도_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any())).thenReturn("H{broken");
        when(redis.delete("product:{20}")).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getDetail(20L, () -> DETAIL)).isEqualTo(DETAIL);
    }

    @Test
    void Redis_조회에_실패하면_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any())).thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getDetail(20L, () -> DETAIL)).isEqualTo(DETAIL);
    }

    @Test
    void Redis_저장에_실패해도_원본을_반환한다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any())).thenReturn("Mgeneration");
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any()))
            .thenThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(cache.getDetail(20L, () -> DETAIL)).isEqualTo(DETAIL);
    }
}
