package com.book.core.coupon.infrastructure.cache;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "coupon.cache", name = "pubsub-enabled", havingValue = "true")
class CouponPolicyLoadSignalConfig {
    /**
     * Redis 없이도 애플리케이션이 기동하도록 자동 시작을 끄고 {@link CouponPolicyLoadListenerStarter}가 구독을 시작합니다.
     */
    @Bean
    RedisMessageListenerContainer couponPolicyLoadListener(
        final RedisConnectionFactory connectionFactory,
        final CouponPolicyLoadSignal signal
    ) {
        final RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setAutoStartup(false);
        container.addMessageListener(signal, new ChannelTopic(CouponPolicyLoadSignal.CHANNEL));
        return container;
    }

    @Bean
    CouponPolicyLoadListenerStarter couponPolicyLoadListenerStarter(
        @Qualifier("couponPolicyLoadListener") final RedisMessageListenerContainer couponPolicyLoadListener
    ) {
        return new CouponPolicyLoadListenerStarter(couponPolicyLoadListener);
    }
}
