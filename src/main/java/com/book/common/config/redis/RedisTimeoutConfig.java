package com.book.common.config.redis;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.TimeoutOptions;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration.LettuceClientConfigurationBuilder;

/**
 * Redis 명령 타임아웃과 연결 초기화 타임아웃을 나눕니다(ADR-0007).<br>
 * Spring Data Redis는 {@code spring.data.redis.timeout}을 Lettuce {@code RedisURI} 타임아웃으로도 넘기고,
 * Lettuce는 이 값을 연결 초기화(HELLO·AUTH 등 핸드셰이크) 제한 시간으로 씁니다. 그래서 명령 타임아웃(300ms)을 그대로 두면 첫 연결과 재연결 초기화도
 * 300ms에 끊깁니다.<br>
 * 명령은 Lettuce {@link TimeoutOptions} 고정 타임아웃으로 {@code spring.data.redis.timeout}에 끊고,
 * {@code RedisURI} 타임아웃은 {@code spring.data.redis.connect-timeout}으로 늘립니다. 핸드셰이크는 Netty 채널에 바로 쓰여
 * {@link TimeoutOptions}를 거치지 않습니다.
 */
@Configuration(proxyBeanMethods = false)
class RedisTimeoutConfig {
    @Bean
    LettuceClientOptionsBuilderCustomizer redisCommandTimeoutCustomizer(final DataRedisProperties properties) {
        return (final ClientOptions.Builder builder) -> builder.timeoutOptions(TimeoutOptions.enabled(properties.getTimeout()));
    }

    @Bean
    LettuceClientConfigurationBuilderCustomizer redisConnectionInitializationTimeoutCustomizer(final DataRedisProperties properties) {
        return (final LettuceClientConfigurationBuilder builder) -> builder.commandTimeout(properties.getConnectTimeout());
    }
}
