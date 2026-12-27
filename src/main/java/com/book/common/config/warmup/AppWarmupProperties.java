package com.book.common.config.warmup;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 기동 직후 자체 HTTP 웜업 요청 실행 조건을 정의합니다.
 */
@ConfigurationProperties(prefix = "app.warmup")
public record AppWarmupProperties(
    @DefaultValue("2000") int totalRequests,
    @DefaultValue("10") int concurrency,
    @DefaultValue("15s") Duration maxDuration,
    @DefaultValue("2s") Duration requestTimeout,
    @DefaultValue({
        "/api/v1/categories",
        "/api/v1/items?limit=20",
        "/api/v1/items?sort=POPULARITY&limit=20",
        "/api/v1/coupons?ids=1",
        "/api/v1/reviews?targetType=PRODUCT&targetId=1&limit=20",
        "/api/v1/reviews/count?targetType=PRODUCT&targetId=1",
        "/api/v1/products/1"
    }) List<String> paths) {
    private static final Duration MIN_DURATION = Duration.ofMillis(1);

    public AppWarmupProperties {
        if (totalRequests < 1) {
            throw new IllegalArgumentException("app.warmup.total-requests must be at least 1.");
        }
        if (concurrency < 1) {
            throw new IllegalArgumentException("app.warmup.concurrency must be at least 1.");
        }
        if (maxDuration == null || maxDuration.compareTo(MIN_DURATION) < 0) {
            throw new IllegalArgumentException("app.warmup.max-duration must be at least 1ms.");
        }
        if (requestTimeout == null || requestTimeout.compareTo(MIN_DURATION) < 0) {
            throw new IllegalArgumentException("app.warmup.request-timeout must be at least 1ms.");
        }
        if (paths == null || paths.isEmpty()) {
            throw new IllegalArgumentException("app.warmup.paths must not be empty.");
        }
        paths = List.copyOf(paths);
        for (final String path : paths) {
            if (!path.startsWith("/") || path.startsWith("//")) {
                throw new IllegalArgumentException("app.warmup.paths entries must be relative paths starting with '/'.");
            }
        }
    }
}
