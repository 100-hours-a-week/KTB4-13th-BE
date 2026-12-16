package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.ProductDetail;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
    private static final long DETAIL_TTL_MILLIS = TimeUnit.DAYS.toMillis(1);
    private static final long MISSING_TTL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final long GENERATION_TTL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final long LOAD_WAIT_TIMEOUT_MILLIS = TimeUnit.SECONDS.toMillis(3);
    private static final RedisScript<String> LOOKUP = RedisScript.of(new ClassPathResource("lua/product-cache-lookup.lua"), String.class);
    private static final RedisScript<Long> STORE = RedisScript.of(new ClassPathResource("lua/product-cache-store.lua"), Long.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final ConcurrentMap<DetailLoad, CompletableFuture<Optional<ProductDetail>>> detailLoads = new ConcurrentHashMap<>();

    @Override
    public Optional<ProductDetail> getDetail(final Long productId, final Supplier<Optional<ProductDetail>> loader) {
        final List<String> keys = cacheKeys(productId);
        final String lookup;
        try {
            lookup = lookup(keys);
            if (lookup != null && lookup.startsWith("H")) {
                return readDetail(lookup);
            }
        } catch (final JacksonException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 상세 캐시 역직렬화에 실패했습니다. productId={}, cause={}", productId, cause);
            deleteDetail(productId);
            return loader.get();
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 상세 캐시 조회에 실패했습니다. productId={}, cause={}", productId, cause);
            return loader.get();
        }
        if (lookup == null || !lookup.startsWith("M")) {
            return loader.get();
        }
        return loadDetailOnce(new DetailLoad(productId, lookup.substring(1)), loader);
    }

    private Optional<ProductDetail> loadDetailOnce(
        final DetailLoad detailLoad,
        final Supplier<Optional<ProductDetail>> loader
    ) {
        final CompletableFuture<Optional<ProductDetail>> result = new CompletableFuture<>();
        final CompletableFuture<Optional<ProductDetail>> inProgress = detailLoads.putIfAbsent(detailLoad, result);
        if (inProgress != null) {
            return awaitDetail(detailLoad.productId(), inProgress, loader);
        }
        try {
            final Optional<ProductDetail> value = loadAndStore(detailLoad.productId(), loader);
            result.complete(value);
            return value;
        } catch (final RuntimeException | Error exception) {
            result.completeExceptionally(exception);
            throw exception;
        } finally {
            detailLoads.remove(detailLoad, result);
        }
    }

    private Optional<ProductDetail> awaitDetail(
        final Long productId,
        final CompletableFuture<Optional<ProductDetail>> inProgress,
        final Supplier<Optional<ProductDetail>> loader
    ) {
        return awaitDetail(productId, inProgress, loader, LOAD_WAIT_TIMEOUT_MILLIS);
    }

    Optional<ProductDetail> awaitDetail(
        final Long productId,
        final CompletableFuture<Optional<ProductDetail>> inProgress,
        final Supplier<Optional<ProductDetail>> loader,
        final long timeoutMillis
    ) {
        try {
            return inProgress.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (final ExecutionException exception) {
            if (exception.getCause() instanceof final RuntimeException failure) {
                throw failure;
            }
            if (exception.getCause() instanceof final Error failure) {
                throw failure;
            }
            throw new IllegalStateException("상품 상세 캐시 로드에 실패했습니다.", exception.getCause());
        } catch (final TimeoutException exception) {
            log.atWarn().addKeyValue("productId", productId).addKeyValue("timeoutMillis", timeoutMillis)
                .log("[PRODUCT] 상품 상세 캐시 로드 대기 시간이 초과되었습니다. productId={}, timeoutMillis={}", productId, timeoutMillis);
            return loader.get();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("상품 상세 캐시 로드 대기가 중단되었습니다.", exception);
        }
    }

    private Optional<ProductDetail> loadAndStore(final Long productId, final Supplier<Optional<ProductDetail>> loader) {
        final List<String> keys = cacheKeys(productId);
        final String lookup;
        try {
            // 직전 로드가 이미 채운 값이 있으면 DB를 다시 조회하지 않습니다.
            lookup = lookup(keys);
            if (lookup != null && lookup.startsWith("H")) {
                return readDetail(lookup);
            }
        } catch (final JacksonException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 상세 캐시 재조회 역직렬화에 실패했습니다. productId={}, cause={}", productId, cause);
            deleteDetail(productId);
            return loader.get();
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 상세 캐시 재조회에 실패했습니다. productId={}, cause={}", productId, cause);
            return loader.get();
        }

        final long started = System.nanoTime();
        final Optional<ProductDetail> value = loader.get();
        // 없는 상품은 JSON null로 짧게 저장해 반복 조회가 DB까지 가지 않게 합니다.
        final long remaining = ttlMillis(value) - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        if (lookup != null && lookup.startsWith("M") && remaining > 0) {
            try {
                final String generation = lookup.substring(1);
                final String payload = mapper.writeValueAsString(value.orElse(null));
                redis.execute(STORE, keys, generation, payload, Long.toString(remaining));
            } catch (final DataAccessException | JacksonException exception) {
                final String cause = exception.getClass().getSimpleName();
                log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                    .log("[PRODUCT] 상품 상세 캐시 저장에 실패했습니다. productId={}, cause={}", productId, cause);
            }
        }
        return value;
    }

    private Optional<ProductDetail> readDetail(final String lookup) {
        return Optional.ofNullable(mapper.readValue(lookup.substring(1), ProductDetail.class));
    }

    private long ttlMillis(final Optional<ProductDetail> value) {
        if (value.isPresent()) {
            return DETAIL_TTL_MILLIS;
        }
        return MISSING_TTL_MILLIS;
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

    private String lookup(final List<String> keys) {
        return redis.execute(LOOKUP, keys, UUID.randomUUID().toString(), Long.toString(GENERATION_TTL_MILLIS));
    }

    private List<String> cacheKeys(final Long productId) {
        return List.of(detailKey(productId), generationKey(productId));
    }

    private String detailKey(final Long productId) {
        return "product:{" + productId + "}";
    }

    private String generationKey(final Long productId) {
        return "product-cache-generation:{" + productId + "}";
    }
}
