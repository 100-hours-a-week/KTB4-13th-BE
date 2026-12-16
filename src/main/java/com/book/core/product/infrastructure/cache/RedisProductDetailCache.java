package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.ProductDetail;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@Slf4j
class RedisProductDetailCache implements ProductDetailCache {
    private static final int MAX_RETRIES = 50;
    private static final long WAIT_BACKOFF_MS = 20L;
    private static final long LOCK_TTL_MS = 3_000L;
    private static final long GENERATION_TTL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> LOOKUP = RedisScript.of(new ClassPathResource("lua/product-detail-cache-lookup.lua"),
        List.class);
    private static final RedisScript<Long> STORE = RedisScript.of(new ClassPathResource("lua/product-detail-cache-store.lua"), Long.class);
    private static final RedisScript<Long> RELEASE_LOCK = RedisScript.of(new ClassPathResource("lua/release-lock.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final ProductDetailCacheProperties properties;
    private final ExecutorService refreshExecutor = Executors.newFixedThreadPool(4, (final Runnable runnable) -> {
        final Thread thread = new Thread(runnable, "product-detail-swr-refresh");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public ProductDetail getDetail(final Long productId, final Supplier<ProductDetail> loader) {
        final String token = UUID.randomUUID().toString();
        for (int retry = 0; retry < MAX_RETRIES; retry++) {
            final List<String> result;
            try {
                result = lookup(productId, token);
            } catch (final DataAccessException exception) {
                final String cause = exception.getClass().getSimpleName();
                log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                    .log("[PRODUCT] 상품 상세 캐시 조회에 실패했습니다. productId={}, cause={}", productId, cause);
                return loader.get();
            }

            if (result == null || result.isEmpty()) {
                return loader.get();
            }

            switch (result.getFirst()) {
                case "HIT" -> {
                    return readCached(productId, result.get(1), loader);
                }
                case "STALE_REFRESH" -> {
                    return handleStaleRefresh(productId, result.get(1), result.get(2), token, loader);
                }
                case "LOAD" -> {
                    return fillCache(productId, result.get(1), token, loader);
                }
                case "WAIT" -> waitBackoff();
                case "BROKEN" -> {
                    deleteDetail(productId);
                    return loader.get();
                }
                default -> throw new IllegalStateException("예상치 못한 Lua 결과: " + result.getFirst());
            }
        }
        throw new IllegalStateException("상품 상세 캐시 채우기 timeout (key=" + detailKey(productId) + ")");
    }

    private ProductDetail handleStaleRefresh(
        final Long productId,
        final String rawValue,
        final String generation,
        final String token,
        final Supplier<ProductDetail> loader
    ) {
        try {
            final ProductDetail cached = mapper.readValue(rawValue, ProductDetail.class);
            refreshInBackground(productId, generation, token, loader);
            return cached;
        } catch (final JacksonException exception) {
            releaseLock(productId, token);
            return handleBrokenValue(productId, exception, loader);
        }
    }

    private ProductDetail readCached(final Long productId, final String rawValue, final Supplier<ProductDetail> loader) {
        try {
            return mapper.readValue(rawValue, ProductDetail.class);
        } catch (final JacksonException exception) {
            return handleBrokenValue(productId, exception, loader);
        }
    }

    private ProductDetail handleBrokenValue(final Long productId, final JacksonException exception, final Supplier<ProductDetail> loader) {
        final String cause = exception.getClass().getSimpleName();
        log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
            .log("[PRODUCT] 상품 상세 캐시 역직렬화에 실패했습니다. productId={}, cause={}", productId, cause);
        deleteDetail(productId);
        return loader.get();
    }

    private void refreshInBackground(
        final Long productId,
        final String generation,
        final String token,
        final Supplier<ProductDetail> loader
    ) {
        try {
            refreshExecutor.execute(() -> {
                try {
                    fillCache(productId, generation, token, loader);
                } catch (final RuntimeException exception) {
                    final String cause = exception.getClass().getSimpleName();
                    log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                        .log("[PRODUCT] 상품 상세 캐시 SWR 백그라운드 갱신에 실패했습니다. productId={}, cause={}", productId, cause);
                }
            });
        } catch (final RejectedExecutionException exception) {
            releaseLock(productId, token);
        }
    }

    private ProductDetail fillCache(
        final Long productId,
        final String generation,
        final String token,
        final Supplier<ProductDetail> loader
    ) {
        final long started = System.nanoTime();
        try {
            final ProductDetail value = loader.get();
            final long remaining = properties.ttlMs() - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            if (remaining > 0) {
                try {
                    final String payload = mapper.writeValueAsString(value);
                    redis.execute(STORE, List.of(detailKey(productId), generationKey(productId)), generation, payload,
                        Long.toString(Instant.now().toEpochMilli()), Long.toString(remaining));
                } catch (final DataAccessException | JacksonException exception) {
                    final String cause = exception.getClass().getSimpleName();
                    log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                        .log("[PRODUCT] 상품 상세 캐시 저장에 실패했습니다. productId={}, cause={}", productId, cause);
                }
            }
            return value;
        } finally {
            releaseLock(productId, token);
        }
    }

    @PreDestroy
    void stopRefreshExecutor() {
        refreshExecutor.shutdown();
    }

    private void releaseLock(final Long productId, final String token) {
        try {
            redis.execute(RELEASE_LOCK, List.of(lockKey(productId)), token);
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 상세 캐시 락 해제에 실패했습니다. productId={}, cause={}", productId, cause);
        }
    }

    private void deleteDetail(final Long productId) {
        try {
            redis.delete(detailKey(productId));
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 상세 캐시 삭제에 실패했습니다. productId={}, cause={}", productId, cause);
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> lookup(final Long productId, final String token) {
        final List<String> keys = List.of(detailKey(productId), lockKey(productId), generationKey(productId));
        return (List<String>) redis.execute(LOOKUP, keys, Long.toString(Instant.now().toEpochMilli()), Long.toString(properties.freshMs()),
            token, Long.toString(LOCK_TTL_MS), UUID.randomUUID().toString(), Long.toString(GENERATION_TTL_MILLIS));
    }

    private void waitBackoff() {
        try {
            Thread.sleep(WAIT_BACKOFF_MS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private String detailKey(final Long productId) {
        return "product:{" + productId + "}";
    }

    private String lockKey(final Long productId) {
        return "product-detail-lock:{" + productId + "}";
    }

    private String generationKey(final Long productId) {
        return "product-cache-generation:{" + productId + "}";
    }
}
