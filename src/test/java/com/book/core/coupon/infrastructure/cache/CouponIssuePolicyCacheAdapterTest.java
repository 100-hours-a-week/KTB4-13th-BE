package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponIssueState.Stock;
import com.book.core.coupon.domain.CouponIssuePolicy;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis를 쓸 수 없을 때 발급 정책 캐시가 DB 로더로 우회하는지 확인합니다(ADR-0007).
 */
class CouponIssuePolicyCacheAdapterTest {
    private static final CouponIssuePolicy POLICY =
        new CouponIssuePolicy(LocalDateTime.of(2099, 1, 1, 0, 0), LocalDateTime.of(2100, 1, 1, 0, 0), 1, false);
    private static final int BREAKER_MINIMUM_CALLS = 20;

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(meters);
    private final CouponIssuePolicyCacheAdapter cache =
        new CouponIssuePolicyCacheAdapter(redis, JsonMapper.builder().build(), new CacheProperties(10_000, 5_000), breaker, meters);
    private final AtomicInteger loads = new AtomicInteger();
    private final Supplier<CouponIssuePolicy> loader = () -> {
        loads.incrementAndGet();
        return POLICY;
    };

    @Test
    void 조회가_Redis_연결에_실패하면_DB_정책을_알_수_없는_재고로_반환하고_우회_횟수를_남긴다() {
        doThrow(new RedisConnectionFailureException("refused")).when(redis).execute(any(), anyList(), anyString(), anyString(), anyString(),
            anyString());

        assertThat(cache.getOrLoad(1L, loader)).isEqualTo(new CouponIssueState(POLICY, Stock.UNKNOWN));
        assertThat(loads).hasValue(1);
        assertThat(bypassCount()).isOne();
    }

    @Test
    void 다른_요청의_갱신을_기다리다_Redis가_타임아웃되면_재시도하지_않고_DB_정책을_반환한다() {
        doReturn(List.of("WAIT", "")).doThrow(new QueryTimeoutException("timeout")).when(redis).execute(any(), anyList(), anyString(),
            anyString(), anyString(), anyString());

        assertThat(cache.getOrLoad(2L, loader)).isEqualTo(new CouponIssueState(POLICY, Stock.UNKNOWN));
        assertThat(loads).hasValue(1);
        assertThat(bypassCount()).isOne();
    }

    @Test
    void 브레이커가_열려_있으면_Redis를_호출하지_않고_DB_정책을_반환한다() {
        openBreaker();
        doReturn(List.of("WAIT", "")).when(redis).execute(any(), anyList(), anyString(), anyString(), anyString(), anyString());

        assertThat(cache.getOrLoad(3L, loader)).isEqualTo(new CouponIssueState(POLICY, Stock.UNKNOWN));
        assertThat(loads).hasValue(1);
        assertThat(bypassCount()).isOne();
        verify(redis, never()).execute(any(), anyList(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void 캐시_저장이_Redis_연결에_실패하면_읽은_정책을_반환하고_락_해제로_다시_기다리지_않는다() {
        doReturn(List.of("LOAD", "")).when(redis).execute(any(), anyList(), anyString(), anyString(), anyString(), anyString());
        doThrow(new RedisConnectionFailureException("refused")).when(redis).opsForHash();

        assertThat(cache.getOrLoad(4L, loader)).isEqualTo(new CouponIssueState(POLICY, Stock.UNKNOWN));
        assertThat(loads).hasValue(1);
        verify(redis, never()).execute(any(), anyList(), anyString());
    }

    @Test
    void 락_해제가_Redis_타임아웃이어도_저장한_정책을_반환한다() {
        doReturn(List.of("LOAD", "")).when(redis).execute(any(), anyList(), anyString(), anyString(), anyString(), anyString());
        doReturn(mock(HashOperations.class)).when(redis).opsForHash();
        doReturn(true).when(redis).expire(anyString(), any(Duration.class));
        doThrow(new QueryTimeoutException("timeout")).when(redis).execute(any(), anyList(), anyString());

        assertThat(cache.getOrLoad(5L, loader)).isEqualTo(new CouponIssueState(POLICY, Stock.UNKNOWN));
        assertThat(loads).hasValue(1);
    }

    private void openBreaker() {
        for (int call = 0; call < BREAKER_MINIMUM_CALLS; call++) {
            breaker.call(() -> {
                throw new QueryTimeoutException("timeout");
            }, () -> null);
        }
    }

    private double bypassCount() {
        return meters.counter("coupon.issue_policy.redis_bypass").count();
    }
}
