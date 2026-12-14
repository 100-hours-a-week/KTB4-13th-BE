package com.book.core.product.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Testcontainers
class RedisProductDisplayCacheIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    @Test
    void 로컬_적중은_Redis를_건너뛰고_다른_인스턴스의_무효화가_끝나면_이전_수량을_반환하지_않는다() {
        final var connection = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connection.afterPropertiesSet();
        try {
            final var template = new StringRedisTemplate(connection);
            final var mapper = JsonMapper.builder().build();
            final var reader = new RedisProductDisplayCache(template, mapper);
            final var writer = new RedisProductDisplayCache(template, mapper);
            final String key = "product-stock:{1}";
            Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                template.opsForValue().set(key, "10");
                assertThat(reader.getStock(1L, () -> 0)).isEqualTo(10);
                template.delete(key);
                Awaitility.await().pollDelay(Duration.ofMillis(100)).atMost(Duration.ofMillis(500))
                    .untilAsserted(() -> assertThat(reader.getStock(1L, () -> 0)).isEqualTo(10));
            });

            writer.beginInvalidation(1L, "deactivate");
            assertThat(reader.getStock(1L, () -> 3)).isEqualTo(3);
            writer.finishInvalidation(1L, "deactivate");
            assertThat(reader.getStock(1L, () -> 2)).isEqualTo(2);
        } finally {
            connection.destroy();
        }
    }
}
