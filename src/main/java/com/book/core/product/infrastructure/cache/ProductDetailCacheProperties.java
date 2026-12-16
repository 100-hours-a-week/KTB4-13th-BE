package com.book.core.product.infrastructure.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "product.detail-cache")
public record ProductDetailCacheProperties(long ttlMs, long freshMs) {
}
