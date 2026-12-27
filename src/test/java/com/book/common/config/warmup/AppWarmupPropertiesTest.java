package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AppWarmupPropertiesTest {
    @Test
    void 총_요청_수와_동시성은_1_이상이어야_한다() {
        assertThatThrownBy(() -> new AppWarmupProperties(0, 1, Duration.ofSeconds(1), Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppWarmupProperties(1, 0, Duration.ofSeconds(1), Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 최대_소요_시간과_요청_타임아웃은_1ms_이상이어야_한다() {
        assertThatThrownBy(() -> new AppWarmupProperties(1, 1, Duration.ZERO, Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppWarmupProperties(1, 1, Duration.ofNanos(999_999L), Duration.ofSeconds(1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppWarmupProperties(1, 1, Duration.ofSeconds(1), Duration.ofNanos(1L), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppWarmupProperties(1, 1, Duration.ofSeconds(1), Duration.ofMillis(-1), List.of("/a")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 웜업_경로_목록은_비어_있을_수_없다() {
        assertThatThrownBy(() -> new AppWarmupProperties(1, 1, Duration.ofSeconds(1), Duration.ofSeconds(1), List.of()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "api/v1/items", "http://example.com/api", "//evil.example/api"})
    void 상대_경로가_아닌_웜업_경로는_거부한다(final String invalidPath) {
        assertThatThrownBy(() -> new AppWarmupProperties(
            10,
            2,
            Duration.ofSeconds(5),
            Duration.ofSeconds(1),
            List.of(invalidPath))).isInstanceOf(IllegalArgumentException.class);
    }
}
