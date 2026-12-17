package com.book.common.config.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * {@code CLIENT PAUSE}로 Redis 응답을 잠시 멈춰, 연결 초기화(핸드셰이크)와 명령이 서로 다른 타임아웃을 따르는지 확인합니다.<br>
 * 두 타임아웃의 차이를 분명히 하려고 연결 타임아웃을 운영 값보다 길게 둡니다.
 */
@Testcontainers
@Tag("integration")
class RedisTimeoutIntegrationTest {
    private static final Duration COMMAND_TIMEOUT = Duration.ofMillis(300);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final long PAUSE_MILLIS = 1_000L;

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    private final ApplicationContextRunner contextRunner =
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class))
            .withUserConfiguration(RedisTimeoutConfig.class)
            .withPropertyValues("spring.data.redis.host=" + redis.getHost(), "spring.data.redis.port=" + redis.getMappedPort(6379),
                "spring.data.redis.timeout=" + COMMAND_TIMEOUT.toMillis() + "ms",
                "spring.data.redis.connect-timeout=" + CONNECT_TIMEOUT.toMillis() + "ms");

    @Test
    void 연결_초기화는_명령_타임아웃보다_오래_걸려도_연결_타임아웃_안에서_끝나면_성공한다() {
        contextRunner.run((context) -> {
            pauseRedisClients();

            assertThat(context.getBean(StringRedisTemplate.class).hasKey("redis-timeout-test")).isFalse();
        });
    }

    @Test
    void 연결된_뒤의_명령은_연결_타임아웃이_아니라_명령_타임아웃에_끊긴다() {
        contextRunner.run((context) -> {
            final StringRedisTemplate redisTemplate = context.getBean(StringRedisTemplate.class);
            redisTemplate.hasKey("redis-timeout-test");
            pauseRedisClients();

            final long startedAt = System.nanoTime();
            assertThatThrownBy(() -> redisTemplate.hasKey("redis-timeout-test")).isInstanceOf(QueryTimeoutException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofMillis(PAUSE_MILLIS));
        });
    }

    private static void pauseRedisClients() throws Exception {
        assertThat(redis.execInContainer("redis-cli", "CLIENT", "PAUSE", Long.toString(PAUSE_MILLIS), "ALL").getStdout()).contains("OK");
    }
}
