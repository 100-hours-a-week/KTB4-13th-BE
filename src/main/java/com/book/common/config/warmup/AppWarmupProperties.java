package com.book.common.config.warmup;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 기동 직후 자체 HTTP 웜업 요청 실행 조건을 정의합니다.
 */
@ConfigurationProperties(prefix = "app.warmup")
public record AppWarmupProperties(
    boolean enabled,
    int totalRequests,
    int concurrency,
    Duration maxDuration,
    Duration requestTimeout,
    List<String> paths) {
    public static final int DEFAULT_TOTAL_REQUESTS = 2000;
    public static final int DEFAULT_CONCURRENCY = 10;
    public static final Duration DEFAULT_MAX_DURATION = Duration.ofSeconds(15);
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(2);
    public static final List<String> DEFAULT_PATHS = List.of(
        "/api/v1/categories",
        "/api/v1/items?limit=20",
        "/api/v1/items?sort=POPULARITY&limit=20",
        "/api/v1/coupons",
        "/api/v1/reviews?targetType=PRODUCT&targetId=1&limit=20",
        "/api/v1/reviews/count?targetType=PRODUCT&targetId=1",
        "/api/v1/products/1");

    public AppWarmupProperties {
        if (totalRequests == 0) {
            totalRequests = DEFAULT_TOTAL_REQUESTS;
        }
        if (totalRequests < 1) {
            throw new IllegalArgumentException("app.warmup.total-requests must be at least 1.");
        }

        if (concurrency == 0) {
            concurrency = DEFAULT_CONCURRENCY;
        }
        if (concurrency < 1) {
            throw new IllegalArgumentException("app.warmup.concurrency must be at least 1.");
        }

        if (maxDuration == null) {
            maxDuration = DEFAULT_MAX_DURATION;
        }
        if (maxDuration.isZero() || maxDuration.isNegative()) {
            throw new IllegalArgumentException("app.warmup.max-duration must be positive.");
        }

        if (requestTimeout == null) {
            requestTimeout = DEFAULT_REQUEST_TIMEOUT;
        }
        if (requestTimeout.isZero() || requestTimeout.isNegative()) {
            throw new IllegalArgumentException("app.warmup.request-timeout must be positive.");
        }

        if (paths == null || paths.isEmpty()) {
            paths = DEFAULT_PATHS;
        } else {
            paths = List.copyOf(paths);
        }

        for (final String path : paths) {
            if (path == null || path.isBlank() || !path.startsWith("/") || path.startsWith("//")) {
                throw new IllegalArgumentException("app.warmup.paths entries must be relative paths starting with '/'.");
            }
        }
    }
}
