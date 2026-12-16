package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.port.ProductPopularityListCache;
import com.book.core.product.application.result.GetProductsResult;
import java.util.List;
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
class RedisProductPopularityListCache implements ProductPopularityListCache {
    static final String GENERATION_KEY = "product-popularity-list-generation:{product-popularity}";
    private static final long LIST_TTL_MILLIS = TimeUnit.HOURS.toMillis(1);
    private static final long LOAD_WAIT_TIMEOUT_MILLIS = TimeUnit.SECONDS.toMillis(3);
    private static final RedisScript<String> LOOKUP =
        RedisScript.of(new ClassPathResource("lua/product-popularity-list-cache-lookup.lua"), String.class);
    private static final RedisScript<Long> STORE =
        RedisScript.of(new ClassPathResource("lua/product-popularity-list-cache-store.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final ConcurrentMap<PopularityListLoad, CompletableFuture<GetProductsResult>> loads = new ConcurrentHashMap<>();

    @Override
    public GetProductsResult getFirstPage(final Long categoryId, final int pageSize, final Supplier<GetProductsResult> loader) {
        final List<String> keys = cacheKeys(categoryId, pageSize);
        final String lookup;
        try {
            lookup = lookup(keys);
            if (lookup != null && lookup.startsWith("H")) {
                return readResult(lookup);
            }
        } catch (final JacksonException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize).addKeyValue("cause", cause)
                .log("[PRODUCT] 인기순 상품 목록 캐시 역직렬화에 실패했습니다. categoryId={}, pageSize={}, cause={}", categoryId, pageSize, cause);
            deleteList(categoryId, pageSize);
            return loader.get();
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize).addKeyValue("cause", cause)
                .log("[PRODUCT] 인기순 상품 목록 캐시 조회에 실패했습니다. categoryId={}, pageSize={}, cause={}", categoryId, pageSize, cause);
            return loader.get();
        }
        if (lookup == null || !lookup.startsWith("M")) {
            return loader.get();
        }
        return loadOnce(new PopularityListLoad(categoryId, pageSize, lookup.substring(1)), loader);
    }

    private GetProductsResult loadOnce(final PopularityListLoad listLoad, final Supplier<GetProductsResult> loader) {
        final CompletableFuture<GetProductsResult> result = new CompletableFuture<>();
        final CompletableFuture<GetProductsResult> inProgress = loads.putIfAbsent(listLoad, result);
        if (inProgress != null) {
            return awaitLoad(listLoad.categoryId(), listLoad.pageSize(), inProgress, loader);
        }
        try {
            final GetProductsResult value = loadAndStore(listLoad.categoryId(), listLoad.pageSize(), loader);
            result.complete(value);
            return value;
        } catch (final RuntimeException | Error exception) {
            result.completeExceptionally(exception);
            throw exception;
        } finally {
            loads.remove(listLoad, result);
        }
    }

    private GetProductsResult awaitLoad(
        final Long categoryId,
        final int pageSize,
        final CompletableFuture<GetProductsResult> inProgress,
        final Supplier<GetProductsResult> loader
    ) {
        return awaitLoad(categoryId, pageSize, inProgress, loader, LOAD_WAIT_TIMEOUT_MILLIS);
    }

    GetProductsResult awaitLoad(
        final Long categoryId,
        final int pageSize,
        final CompletableFuture<GetProductsResult> inProgress,
        final Supplier<GetProductsResult> loader,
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
            throw new IllegalStateException("인기순 상품 목록 캐시 로드에 실패했습니다.", exception.getCause());
        } catch (final TimeoutException exception) {
            log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize)
                .addKeyValue("timeoutMillis", timeoutMillis)
                .log("[PRODUCT] 인기순 상품 목록 캐시 로드 대기 시간이 초과되었습니다. categoryId={}, pageSize={}, timeoutMillis={}", categoryId, pageSize,
                    timeoutMillis);
            return loader.get();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("인기순 상품 목록 캐시 로드 대기가 중단되었습니다.", exception);
        }
    }

    private GetProductsResult loadAndStore(final Long categoryId, final int pageSize, final Supplier<GetProductsResult> loader) {
        final List<String> keys = cacheKeys(categoryId, pageSize);
        final String lookup;
        try {
            // 직전 로드가 이미 채운 값이 있으면 DB를 다시 조회하지 않습니다.
            lookup = lookup(keys);
            if (lookup != null && lookup.startsWith("H")) {
                return readResult(lookup);
            }
        } catch (final JacksonException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize).addKeyValue("cause", cause)
                .log("[PRODUCT] 인기순 상품 목록 캐시 재조회 역직렬화에 실패했습니다. categoryId={}, pageSize={}, cause={}", categoryId, pageSize, cause);
            deleteList(categoryId, pageSize);
            return loader.get();
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize).addKeyValue("cause", cause)
                .log("[PRODUCT] 인기순 상품 목록 캐시 재조회에 실패했습니다. categoryId={}, pageSize={}, cause={}", categoryId, pageSize, cause);
            return loader.get();
        }

        final long started = System.nanoTime();
        final GetProductsResult value = loader.get();
        final long remaining = LIST_TTL_MILLIS - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        if (lookup != null && lookup.startsWith("M") && remaining > 0) {
            try {
                final String generation = lookup.substring(1);
                final String payload = mapper.writeValueAsString(value);
                redis.execute(STORE, keys, generation, payload, Long.toString(remaining));
            } catch (final DataAccessException | JacksonException exception) {
                final String cause = exception.getClass().getSimpleName();
                log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize).addKeyValue("cause", cause)
                    .log("[PRODUCT] 인기순 상품 목록 캐시 저장에 실패했습니다. categoryId={}, pageSize={}, cause={}", categoryId, pageSize, cause);
            }
        }
        return value;
    }

    private GetProductsResult readResult(final String lookup) {
        return mapper.readValue(lookup.substring(1), GetProductsResult.class);
    }

    private void deleteList(final Long categoryId, final int pageSize) {
        try {
            redis.delete(listKey(categoryId, pageSize));
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("categoryId", categoryId).addKeyValue("pageSize", pageSize).addKeyValue("cause", cause)
                .log("[PRODUCT] 인기순 상품 목록 캐시 삭제에 실패했습니다. categoryId={}, pageSize={}, cause={}", categoryId, pageSize, cause);
        }
    }

    private String lookup(final List<String> keys) {
        return redis.execute(LOOKUP, keys, UUID.randomUUID().toString());
    }

    private List<String> cacheKeys(final Long categoryId, final int pageSize) {
        return List.of(listKey(categoryId, pageSize), GENERATION_KEY);
    }

    private String listKey(final Long categoryId, final int pageSize) {
        if (categoryId == null) {
            return "product-popularity-list:{product-popularity}:all:" + pageSize;
        }
        return "product-popularity-list:{product-popularity}:" + categoryId + ":" + pageSize;
    }
}
