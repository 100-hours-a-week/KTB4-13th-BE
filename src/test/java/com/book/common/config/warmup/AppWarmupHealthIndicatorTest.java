package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

class AppWarmupHealthIndicatorTest {
    @Test
    void 웜업_완료_전에는_OUT_OF_SERVICE이고_완료_후에는_UP을_반환한다() {
        final AppWarmupHealthIndicator indicator = new AppWarmupHealthIndicator();

        assertThat(indicator.isCompleted()).isFalse();
        assertThat(indicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);

        indicator.markCompleted();

        assertThat(indicator.isCompleted()).isTrue();
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }
}
