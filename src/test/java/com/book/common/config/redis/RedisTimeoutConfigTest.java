package com.book.common.config.redis;

import static org.assertj.core.api.Assertions.assertThat;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.TimeoutOptions.TimeoutSource;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

class RedisTimeoutConfigTest {
    private final ApplicationContextRunner contextRunner =
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class))
            .withUserConfiguration(RedisTimeoutConfig.class)
            .withPropertyValues("spring.data.redis.timeout=300ms", "spring.data.redis.connect-timeout=500ms");

    @Test
    void 명령은_명령_타임아웃으로_끊고_연결_초기화는_연결_타임아웃까지_기다린다() {
        contextRunner.run((context) -> {
            final LettuceClientConfiguration configuration = context.getBean(LettuceConnectionFactory.class).getClientConfiguration();
            final ClientOptions clientOptions = configuration.getClientOptions().orElseThrow();
            final TimeoutSource commandTimeout = clientOptions.getTimeoutOptions().getSource();

            assertThat(clientOptions.getTimeoutOptions().isTimeoutCommands()).isTrue();
            assertThat(Duration.of(commandTimeout.getTimeout(null), commandTimeout.getTimeUnit().toChronoUnit())).isEqualTo(
                Duration.ofMillis(300));
            assertThat(configuration.getCommandTimeout()).isEqualTo(Duration.ofMillis(500));
            assertThat(clientOptions.getSocketOptions().getConnectTimeout()).isEqualTo(Duration.ofMillis(500));
        });
    }
}
