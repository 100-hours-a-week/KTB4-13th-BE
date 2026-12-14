package com.book.core.cart.application.port;

import com.book.core.cart.domain.CartAddRequest;
import java.time.LocalDateTime;
import java.util.Optional;

public interface CartAddRequestRepositoryPort {
    Optional<CartAddRequest> findByCartIdAndRequestKey(final Long cartId, final String requestKey);

    CartAddRequest save(final CartAddRequest request);

    void deleteCreatedBefore(final Long cartId, final LocalDateTime threshold);
}
