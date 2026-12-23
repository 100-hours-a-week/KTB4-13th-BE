package com.book.core.coupon.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

class CouponPolicyLoadSignalConfigTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withUserConfiguration(CouponPolicyLoadSignalConfig.class)
        .withBean(CouponPolicyLoadSignal.class)
        .withBean(RedisConnectionFactory.class, () -> {
            final LettuceConnectionFactory unreachable = new LettuceConnectionFactory("127.0.0.1", 1);
            unreachable.afterPropertiesSet();
            return unreachable;
        });

    @Test
    void 설정을_켜지_않으면_구독_컨테이너를_만들지_않는다() {
        contextRunner
            .run((final AssertableApplicationContext context) -> assertThat(context).doesNotHaveBean(RedisMessageListenerContainer.class));
    }

    @Test
    void Redis에_연결할_수_없어도_구독을_켠_애플리케이션은_기동한다() {
        contextRunner.withPropertyValues("coupon.cache.pubsub-enabled=true").run((final AssertableApplicationContext context) -> {
            assertThat(context).hasNotFailed();
            final RedisMessageListenerContainer listener = context.getBean(RedisMessageListenerContainer.class);
            assertThat(context).hasSingleBean(CouponPolicyLoadListenerStarter.class);

            context.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0], context.getSourceApplicationContext(),
                Duration.ZERO));
            Thread.sleep(500);

            assertThat(context.getSourceApplicationContext().isActive()).isTrue();
            assertThat(listener.isListening()).isFalse();
        });
    }

    @Test
    void 구독_시작에_실패하면_예외를_전파하지_않고_다음_시도를_위해_중지한다() {
        final RedisMessageListenerContainer listener = mock(RedisMessageListenerContainer.class);
        final CouponPolicyLoadListenerStarter starter = new CouponPolicyLoadListenerStarter(listener);
        doThrow(new IllegalStateException("Redis unavailable")).when(listener).start();

        assertThatCode(starter::startListener).doesNotThrowAnyException();

        verify(listener).stop();
        starter.close();
    }
}
