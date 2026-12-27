package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AppWarmupPropertiesTest {
    @Test
    void 누락된_설정값은_기본값으로_채워진다() {
        final AppWarmupProperties properties = new AppWarmupProperties(true, 0, 0, null, null, null);

        assertThat(properties.enabled()).isTrue();
        assertThat(properties.totalRequests()).isEqualTo(AppWarmupProperties.DEFAULT_TOTAL_REQUESTS);
        assertThat(properties.concurrency()).isEqualTo(AppWarmupProperties.DEFAULT_CONCURRENCY);
        assertThat(properties.maxDuration()).isEqualTo(AppWarmupProperties.DEFAULT_MAX_DURATION);
        assertThat(properties.requestTimeout()).isEqualTo(AppWarmupProperties.DEFAULT_REQUEST_TIMEOUT);
        assertThat(properties.paths()).isEqualTo(AppWarmupProperties.DEFAULT_PATHS);
    }

    @Test
    void 총_요청_수와_동시성은_양수여야_한다() {
        assertThatThrownBy(() -> new AppWarmupProperties(true, -1, 1, Duration.ofSeconds(1), Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppWarmupProperties(true, 1, -1, Duration.ofSeconds(1), Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 최대_소요_시간과_요청_타임아웃은_양수여야_한다() {
        assertThatThrownBy(() -> new AppWarmupProperties(true, 1, 1, Duration.ZERO, Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppWarmupProperties(true, 1, 1, Duration.ofSeconds(1), Duration.ofMillis(-1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "api/v1/items", "http://example.com/api", "//evil.example/api"})
    void 상대_경로가_아닌_웜업_경로는_거부한다(final String invalidPath) {
        assertThatThrownBy(() -> new AppWarmupProperties(
            true,
            10,
            2,
            Duration.ofSeconds(5),
            Duration.ofSeconds(1),
            List.of(invalidPath))).isInstanceOf(IllegalArgumentException.class);
    }
}
