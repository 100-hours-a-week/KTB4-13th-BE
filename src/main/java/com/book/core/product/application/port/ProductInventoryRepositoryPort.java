package com.book.core.product.application.port;

import java.util.Optional;

public interface ProductInventoryRepositoryPort {
    boolean reserve(final Long productId, final int quantity);

    int availableQuantity(final Long productId);

    Optional<Integer> findAvailableQuantityForActiveProduct(final Long productId);

    boolean release(final Long productId, final int quantity);

    boolean complete(final Long productId, final int quantity);

    boolean restore(final Long productId, final int quantity);

    boolean receive(final Long productId, final int quantity);

}
