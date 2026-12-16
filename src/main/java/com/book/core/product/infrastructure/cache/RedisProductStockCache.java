package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.port.ProductStockCache;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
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
class RedisProductStockCache implements ProductStockCache {
    static final long LOCAL_STOCK_TTL_MILLIS = 1_000L;
    private static final long GENERATION_TTL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final RedisScript<String> LOOKUP = RedisScript.of(new ClassPathResource("lua/product-cache-lookup.lua"), String.class);
    private static final RedisScript<Long> STORE = RedisScript.of(new ClassPathResource("lua/product-cache-store.lua"), Long.class);
    private static final RedisScript<Long> INVALIDATE = RedisScript.of("return redis.call('DEL', KEYS[1], KEYS[2])", Long.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Cache<Long, LocalStock> localStock = Caffeine.newBuilder().maximumSize(10_000)
        .expireAfterWrite(LOCAL_STOCK_TTL_MILLIS, TimeUnit.MILLISECONDS).build();
    private final ConcurrentMap<StockLoad, CompletableFuture<Integer>> stockLoads = new ConcurrentHashMap<>();

    @Override
    public int getStock(final Long productId, final IntSupplier loader) {
        final LocalStock local = localStock.getIfPresent(productId);
        if (local != null && local.isFresh()) {
            return local.quantity();
        }
        final String lookup;
        final long started = System.nanoTime();
        try {
            lookup = lookup(productId);
            if (lookup != null && !lookup.startsWith("M")) {
                final int quantity = readQuantity(lookup);
                final LocalStock stock = new LocalStock(quantity, started);
                if (lookup.startsWith("L") && stock.isFresh()) {
                    localStock.put(productId, stock);
                }
                return quantity;
            }
        } catch (final JacksonException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 재고 캐시 역직렬화에 실패했습니다. productId={}, cause={}", productId, cause);
            deleteStock(productId);
            return loader.getAsInt();
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 재고 캐시 조회에 실패했습니다. productId={}, cause={}", productId, cause);
            return loader.getAsInt();
        }
        if (lookup == null) {
            return loader.getAsInt();
        }
        return loadStockOnce(new StockLoad(productId, lookup.substring(1)), loader);
    }

    @Override
    public void invalidateStock(final Long productId) {
        redis.execute(INVALIDATE, cacheKeys(productId));
        localStock.invalidate(productId);
    }

    private int loadStockOnce(final StockLoad stockLoad, final IntSupplier loader) {
        final CompletableFuture<Integer> result = new CompletableFuture<>();
        final CompletableFuture<Integer> inProgress = stockLoads.putIfAbsent(stockLoad, result);
        if (inProgress != null) {
            return awaitStock(inProgress);
        }
        try {
            final int quantity = loadAndStore(stockLoad.productId(), loader);
            result.complete(quantity);
            return quantity;
        } catch (final RuntimeException | Error exception) {
            result.completeExceptionally(exception);
            throw exception;
        } finally {
            stockLoads.remove(stockLoad, result);
        }
    }

    private int awaitStock(final CompletableFuture<Integer> inProgress) {
        try {
            return inProgress.join();
        } catch (final CompletionException exception) {
            if (exception.getCause() instanceof final RuntimeException failure) {
                throw failure;
            }
            if (exception.getCause() instanceof final Error failure) {
                throw failure;
            }
            throw exception;
        }
    }

    private int loadAndStore(final Long productId, final IntSupplier loader) {
        final String lookup;
        try {
            // A preceding load may have filled the key between this request's Redis lookup and registration.
            lookup = lookup(productId);
            if (lookup != null && !lookup.startsWith("M")) {
                return readQuantity(lookup);
            }
        } catch (final DataAccessException | JacksonException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 재고 캐시 재조회에 실패했습니다. productId={}, cause={}", productId, cause);
            return loader.getAsInt();
        }

        final int quantity = loader.getAsInt();
        if (lookup != null) {
            try {
                redis.execute(STORE, cacheKeys(productId), lookup.substring(1), Integer.toString(quantity));
            } catch (final DataAccessException exception) {
                final String cause = exception.getClass().getSimpleName();
                log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                    .log("[PRODUCT] 상품 재고 캐시 저장에 실패했습니다. productId={}, cause={}", productId, cause);
            }
        }
        return quantity;
    }

    private String lookup(final Long productId) {
        return redis.execute(LOOKUP, cacheKeys(productId), UUID.randomUUID().toString(), Long.toString(GENERATION_TTL_MILLIS),
            Long.toString(LOCAL_STOCK_TTL_MILLIS));
    }

    private int readQuantity(final String lookup) {
        return mapper.readValue(lookup.substring(1), Integer.class);
    }

    private void deleteStock(final Long productId) {
        try {
            redis.delete(stockKey(productId));
        } catch (final DataAccessException exception) {
            final String cause = exception.getClass().getSimpleName();
            log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                .log("[PRODUCT] 상품 재고 캐시 삭제에 실패했습니다. productId={}, cause={}", productId, cause);
        }
    }

    private List<String> cacheKeys(final Long productId) {
        return List.of(stockKey(productId), "product-cache-generation:{" + productId + "}",
            "product-cache-invalidators:{" + productId + "}");
    }

    private String stockKey(final Long productId) {
        return "product-stock:{" + productId + "}";
    }

    private record LocalStock(int quantity, long started) {
        private boolean isFresh() {
            return System.nanoTime() - started < TimeUnit.MILLISECONDS.toNanos(LOCAL_STOCK_TTL_MILLIS);
        }
    }

    private record StockLoad(Long productId, String generation) {
    }
}
