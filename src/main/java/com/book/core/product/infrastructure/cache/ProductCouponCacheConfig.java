package com.book.core.product.infrastructure.cache;

import com.book.core.product.application.service.ProductCouponReader;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.SimpleCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableCaching
@ConditionalOnProperty(prefix = "app.product.coupon-cache", name = "enabled", havingValue = "true")
class ProductCouponCacheConfig implements CachingConfigurer {
    private static final Duration TTL = Duration.ofSeconds(10);

    @Bean
    RedisCacheManager productCouponCacheManager(final RedisConnectionFactory connectionFactory, final ObjectMapper objectMapper) {
        final var valueType = objectMapper.getTypeFactory().constructCollectionType(List.class, Long.class);
        final var serializer = new JacksonJsonRedisSerializer<List<Long>>(objectMapper, valueType);
        final var configuration = RedisCacheConfiguration.defaultCacheConfig().entryTtl(TTL).disableCachingNullValues()
            .serializeValuesWith(SerializationPair.fromSerializer(serializer));
        return RedisCacheManager.builder(connectionFactory).withCacheConfiguration(ProductCouponReader.CACHE_NAME, configuration)
            .disableCreateOnMissingCache().build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new SimpleCacheErrorHandler() {
            @Override
            public void handleCacheGetError(final RuntimeException exception, final Cache cache, final Object key) {
                if (!isUnavailable(exception, cache)) {
                    super.handleCacheGetError(exception, cache, key);
                }
            }

            @Override
            public void handleCachePutError(final RuntimeException exception, final Cache cache, final Object key, final Object value) {
                if (!isUnavailable(exception, cache)) {
                    super.handleCachePutError(exception, cache, key, value);
                }
            }
        };
    }

    private boolean isUnavailable(final RuntimeException exception, final Cache cache) {
        return ProductCouponReader.CACHE_NAME.equals(cache.getName())
            && (exception instanceof DataAccessResourceFailureException || exception instanceof QueryTimeoutException);
    }
}
