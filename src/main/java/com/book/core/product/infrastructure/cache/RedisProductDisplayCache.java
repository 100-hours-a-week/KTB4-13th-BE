package com.book.core.product.infrastructure.cache;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductDisplayCache;
import com.book.core.product.application.result.ProductDetail;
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
class RedisProductDisplayCache implements ProductDisplayCache {
    private static final long DETAIL_TTL_MILLIS = TimeUnit.DAYS.toMillis(1);
    private static final long GENERATION_TTL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final long NO_TTL = 0L;
    private static final long LOCAL_STOCK_TTL_MILLIS = 1_000L;
    private static final RedisScript<String> LOOKUP = RedisScript.of(new ClassPathResource("lua/display-lookup.lua"), String.class);
    private static final RedisScript<Long> STORE = RedisScript.of(new ClassPathResource("lua/display-store.lua"), Long.class);
    private static final RedisScript<Long> INVALIDATE_STOCK = RedisScript.of("return redis.call('DEL', KEYS[1], KEYS[2])", Long.class);
    private static final RedisScript<Long> BEGIN_INVALIDATION =
        RedisScript.of(new ClassPathResource("lua/display-begin-invalidation.lua"), Long.class);
    private static final RedisScript<Long> FINISH_INVALIDATION =
        RedisScript.of(new ClassPathResource("lua/display-finish-invalidation.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Cache<Long, LocalStock> localStock = Caffeine.newBuilder().maximumSize(10_000)
        .expireAfterWrite(LOCAL_STOCK_TTL_MILLIS, TimeUnit.MILLISECONDS).build();
    private final ConcurrentMap<StockLoad, CompletableFuture<Integer>> stockLoads = new ConcurrentHashMap<>();

    @Override
    public ProductDetail getDetail(final Long productId, final Supplier<ProductDetail> loader) {
        return getOrLoad(productId, detailKey(productId), DETAIL_TTL_MILLIS, ProductDetail.class, loader);
    }

    @Override
    public int getStock(final Long productId, final IntSupplier loader) {
        final LocalStock local = localStock.getIfPresent(productId);
        if (local != null && local.isFresh()) {
            return local.quantity();
        }
        final String key = stockKey(productId);
        final String lookup;
        final long started = System.nanoTime();
        try {
            lookup = redis.execute(LOOKUP, cacheKeys(productId, key), UUID.randomUUID().toString(),
                Long.toString(GENERATION_TTL_MILLIS), Long.toString(LOCAL_STOCK_TTL_MILLIS));
            if (lookup != null && lookup.startsWith("L")) {
                final LocalStock stock = new LocalStock(mapper.readValue(lookup.substring(1), Integer.class), started);
                if (stock.isFresh()) {
                    localStock.put(productId, stock);
                }
                return stock.quantity();
            }
            if (lookup != null && lookup.startsWith("H")) {
                return mapper.readValue(lookup.substring(1), Integer.class);
            }
        } catch (final DataAccessException | JacksonException exception) {
            return loader.getAsInt();
        }
        if (lookup == null) {
            return loader.getAsInt();
        }
        return loadStockOnce(new StockLoad(productId, lookup.substring(1)), key, loader);
    }

    private int loadStockOnce(final StockLoad stockLoad, final String key, final IntSupplier loader) {
        final CompletableFuture<Integer> result = new CompletableFuture<>();
        final CompletableFuture<Integer> inProgress = stockLoads.putIfAbsent(stockLoad, result);
        if (inProgress != null) {
            return awaitStock(inProgress);
        }
        try {
            // A preceding load may have filled the key between this request's Redis lookup and registration.
            final int quantity = getOrLoad(stockLoad.productId(), key, NO_TTL, Integer.class, loader::getAsInt);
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

    @Override
    public void invalidateStock(final Long productId) {
        redis.execute(INVALIDATE_STOCK, List.of(stockKey(productId), generationKey(productId)));
        localStock.invalidate(productId);
    }

    @Override
    public void beginInvalidation(final Long productId, final String token) {
        try {
            if (!Long.valueOf(1L).equals(redis.execute(BEGIN_INVALIDATION, invalidationKeys(productId), token))) {
                throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE);
            }
            localStock.invalidate(productId);
            // Redis blocks new local fills. Let every instance's previous entry expire before commit.
            Thread.sleep(LOCAL_STOCK_TTL_MILLIS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE, exception);
        } catch (final DataAccessException exception) {
            log.warn("상품 표시 캐시 무효화를 시작할 수 없습니다. productId={}", productId, exception);
            throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE, exception);
        }
    }

    @Override
    public void finishInvalidation(final Long productId, final String token) {
        try {
            redis.execute(FINISH_INVALIDATION, invalidationKeys(productId), token);
        } catch (final DataAccessException exception) {
            log.warn("상품 표시 캐시의 무효화 상태를 해제할 수 없습니다. productId={}", productId, exception);
        }
    }

    private <T> T getOrLoad(
        final Long productId,
        final String valueKey,
        final long ttlMillis,
        final Class<T> type,
        final Supplier<T> loader
    ) {
        final List<String> keys = cacheKeys(productId, valueKey);
        final String lookup;
        try {
            lookup = lookup(keys);
            if (lookup != null && lookup.startsWith("H")) {
                return mapper.readValue(lookup.substring(1), type);
            }
        } catch (final DataAccessException | JacksonException exception) {
            return loader.get();
        }

        final long started = System.nanoTime();
        final T value = loader.get();
        final long remaining = ttlMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        if (lookup != null && (ttlMillis == NO_TTL || remaining > 0)) {
            try {
                final String generation = lookup.substring(1);
                final String payload = mapper.writeValueAsString(value);
                if (ttlMillis == NO_TTL) {
                    redis.execute(STORE, keys, generation, payload);
                } else {
                    redis.execute(STORE, keys, generation, payload, Long.toString(remaining));
                }
            } catch (final DataAccessException | JacksonException exception) {
                // The value was already read from MySQL.
            }
        }
        return value;
    }

    private List<String> cacheKeys(final Long productId, final String key) {
        return List.of(key, generationKey(productId), invalidatorsKey(productId));
    }

    private String lookup(final List<String> keys) {
        return redis.execute(LOOKUP, keys, UUID.randomUUID().toString(), Long.toString(GENERATION_TTL_MILLIS));
    }

    private List<String> invalidationKeys(final Long productId) {
        return List.of(invalidatorsKey(productId), generationKey(productId), detailKey(productId), stockKey(productId));
    }

    private String detailKey(final Long productId) {
        return "product:{" + productId + "}";
    }

    private String stockKey(final Long productId) {
        return "product-stock:{" + productId + "}";
    }

    private String generationKey(final Long productId) {
        return "product-cache-generation:{" + productId + "}";
    }

    private String invalidatorsKey(final Long productId) {
        return "product-cache-invalidators:{" + productId + "}";
    }

    private record LocalStock(int quantity, long started) {
        private boolean isFresh() {
            return System.nanoTime() - started < TimeUnit.MILLISECONDS.toNanos(LOCAL_STOCK_TTL_MILLIS);
        }
    }

    private record StockLoad(Long productId, String generation) {
    }
}
