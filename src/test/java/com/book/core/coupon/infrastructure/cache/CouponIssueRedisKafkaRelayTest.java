package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.book.common.config.redis.RedisCircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(OutputCaptureExtension.class)
class CouponIssueRedisKafkaRelayTest {
    private static final String STREAM = "coupon:issuance";
    private static final int MINIMUM_CALLS = 20;

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(new SimpleMeterRegistry());
    @SuppressWarnings("unchecked")
    private final CouponIssueRedisKafkaRelay relay = new CouponIssueRedisKafkaRelay(redis, mock(KafkaTemplate.class), breaker);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(relay, "stream", STREAM);
        ReflectionTestUtils.setField(relay, "topic", "coupon-issuance");
    }

    @Test
    void 브레이커가_열려_있으면_이번_주기에는_Redis를_호출하지_않고_경고도_남기지_않는다(final CapturedOutput output) {
        for (int call = 0; call < MINIMUM_CALLS; call++) {
            breaker.call(() -> {
                throw new QueryTimeoutException("timeout");
            }, () -> null);
        }

        relay.relay();

        verifyNoInteractions(redis);
        assertThat(output).doesNotContain("발행 재시도");
    }

    @Test
    void Redis_호출_실패는_공유_브레이커에_기록되어_브레이커가_열리면_Redis를_호출하지_않는다() {
        doThrow(new QueryTimeoutException("timeout")).when(redis).execute(any(), anyList(), anyString());
        for (int cycle = 0; cycle < MINIMUM_CALLS; cycle++) {
            relay.relay();
        }
        clearInvocations(redis);

        relay.relay();

        verifyNoInteractions(redis);
    }

    @Test
    void Redis_호출에_실패한_다음_주기에는_소비자_그룹을_다시_초기화한다() {
        doReturn(1L).when(redis).execute(any(), anyList(), anyString());
        doThrow(new QueryTimeoutException("timeout")).doReturn(List.of("0-0")).when(redis).execute(any(), anyList(), anyString(),
            anyString(), anyString());

        relay.relay();
        relay.relay();
        relay.relay();

        verify(redis, times(2)).execute(any(), eq(List.of(STREAM)), eq(CouponIssueRedisKafkaRelay.GROUP));
    }
}
