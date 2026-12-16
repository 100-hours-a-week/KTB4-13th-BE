package com.book.core.product.infrastructure.cache;

import java.util.concurrent.TimeUnit;

record LocalStock(int quantity, long started) {
    boolean isFresh(final long ttlMillis) {
        return System.nanoTime() - started < TimeUnit.MILLISECONDS.toNanos(ttlMillis);
    }
}
