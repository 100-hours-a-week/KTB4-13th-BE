package com.book.core.product.infrastructure.cache;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.application.port.ProductDisplayCache;
import com.book.core.product.application.result.ProductDetail;
import java.util.List;
import java.util.UUID;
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
    private static final long DETAIL_TTL_MILLIS = 60_000L;
    private static final long STOCK_TTL_MILLIS = 250L;
    private static final RedisScript<String> LOOKUP = RedisScript.of(new ClassPathResource("lua/display-lookup.lua"), String.class);
    private static final RedisScript<Long> STORE = RedisScript.of(new ClassPathResource("lua/display-store.lua"), Long.class);
    private static final RedisScript<Long> BEGIN_INVALIDATION =
        RedisScript.of(new ClassPathResource("lua/display-begin-invalidation.lua"), Long.class);
    private static final RedisScript<Long> FINISH_INVALIDATION =
        RedisScript.of(new ClassPathResource("lua/display-finish-invalidation.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    @Override
    public ProductDetail getDetail(final Long productId, final Supplier<ProductDetail> loader) {
        return getOrLoad(productId, detailKey(productId), DETAIL_TTL_MILLIS, ProductDetail.class, loader);
    }

    @Override
    public int getStock(final Long productId, final IntSupplier loader) {
        return getOrLoad(productId, stockKey(productId), STOCK_TTL_MILLIS, Integer.class, loader::getAsInt);
    }

    @Override
    public void beginInvalidation(final Long productId, final String token) {
        try {
            if (!Long.valueOf(1L).equals(redis.execute(BEGIN_INVALIDATION, invalidationKeys(productId), token))) {
                throw new CoreException(ErrorCode.PRODUCT_DEACTIVATION_UNAVAILABLE);
            }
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
        final var keys = List.of(valueKey, generationKey(productId), invalidatorsKey(productId));
        final String lookup;
        try {
            lookup = redis.execute(LOOKUP, keys, UUID.randomUUID().toString(), Long.toString(DETAIL_TTL_MILLIS));
            if (lookup != null && lookup.startsWith("H")) {
                return mapper.readValue(lookup.substring(1), type);
            }
        } catch (final DataAccessException | JacksonException exception) {
            return loader.get();
        }

        final long started = System.nanoTime();
        final T value = loader.get();
        final long remaining = ttlMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        if (lookup != null && remaining > 0) {
            try {
                redis.execute(STORE, keys, lookup.substring(1), mapper.writeValueAsString(value), Long.toString(remaining));
            } catch (final DataAccessException | JacksonException exception) {
                // The value was already read from MySQL.
            }
        }
        return value;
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
}
