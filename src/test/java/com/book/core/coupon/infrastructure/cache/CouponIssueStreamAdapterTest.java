package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import com.book.common.config.redis.RedisCircuitBreaker;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.application.command.IssuanceRequested;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

class CouponIssueStreamAdapterTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final CouponIssueStreamAdapter adapter =
        new CouponIssueStreamAdapter(redis, JsonMapper.builder().build(), new SoldOutProperties(86400, 0),
            new RedisCircuitBreaker(new SimpleMeterRegistry()));

    @Test
    void Redis를_쓸_수_없으면_원인_예외를_담아_쿠폰_발급_접수를_차단한다() {
        ReflectionTestUtils.setField(adapter, "stream", "coupon:issuance");
        final QueryTimeoutException timeout = new QueryTimeoutException("timeout");
        doThrow(timeout).when(redis).execute(any(), anyList(), anyString(), anyString(), anyString());

        assertThatThrownBy(() -> adapter.reserve(new IssuanceRequested(1L, 2L, 1L))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> {
                assertThat(exception.errorCode()).isEqualTo(ErrorCode.COUPON_ISSUE_UNAVAILABLE);
                assertThat(exception.getCause()).isSameAs(timeout);
            });
    }
}
