package com.book.common.config.warmup;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * 기동 웜업 완료 전까지 헬스 상태를 {@code OUT_OF_SERVICE}로 유지해 조기 트래픽 유입을 차단합니다.
 */
public class AppWarmupHealthIndicator implements HealthIndicator {
    private final AtomicBoolean completed = new AtomicBoolean(false);

    @Override
    public Health health() {
        if (completed.get()) {
            return Health.up().build();
        }
        return Health.outOfService().build();
    }

    /**
     * 웜업 완료를 기록해 헬스 상태를 {@code UP}으로 전환합니다.
     */
    public void markCompleted() {
        completed.set(true);
    }

    /**
     * 웜업 완료 여부를 반환합니다.
     *
     * @return 웜업이 완료되었으면 {@code true}
     */
    public boolean isCompleted() {
        return completed.get();
    }
}
