package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.port.ProductDetailCache;
import com.book.core.product.application.result.ProductDetail;
import java.util.List;
import java.util.UUID;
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
    private static final long DETAIL_TTL_MILLIS = TimeUnit.DAYS.toMillis(1);
    private static final long GENERATION_TTL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final RedisScript<String> LOOKUP = RedisScript.of(new ClassPathResource("lua/product-cache-lookup.lua"), String.class);
    private static final RedisScript<Long> STORE = RedisScript.of(new ClassPathResource("lua/product-cache-store.lua"), Long.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    @Override
    public ProductDetail getDetail(final Long productId, final Supplier<ProductDetail> loader) {
        final List<String> keys = List.of(detailKey(productId), generationKey(productId), invalidatorsKey(productId));
        final String lookup;
        try {
            lookup = lookup(keys);
            if (lookup != null && lookup.startsWith("H")) {
                return mapper.readValue(lookup.substring(1), ProductDetail.class);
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

        final long started = System.nanoTime();
        final ProductDetail value = loader.get();
        final long remaining = DETAIL_TTL_MILLIS - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        if (lookup != null && remaining > 0) {
            try {
                final String generation = lookup.substring(1);
                final String payload = mapper.writeValueAsString(value);
                redis.execute(STORE, keys, generation, payload, Long.toString(remaining));
            } catch (final DataAccessException | JacksonException exception) {
                final String cause = exception.getClass().getSimpleName();
                log.atWarn().addKeyValue("productId", productId).addKeyValue("cause", cause)
                    .log("[PRODUCT] 상품 상세 캐시 저장에 실패했습니다. productId={}, cause={}", productId, cause);
            }
        }
        return value;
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

    private String detailKey(final Long productId) {
        return "product:{" + productId + "}";
    }

    private String generationKey(final Long productId) {
        return "product-cache-generation:{" + productId + "}";
    }

    private String invalidatorsKey(final Long productId) {
        return "product-cache-invalidators:{" + productId + "}";
    }
}
