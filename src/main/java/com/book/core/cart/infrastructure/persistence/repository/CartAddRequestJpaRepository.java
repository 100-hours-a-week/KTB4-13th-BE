package com.book.core.cart.infrastructure.persistence.repository;

import com.book.core.cart.domain.CartAddRequest;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface CartAddRequestJpaRepository extends JpaRepository<CartAddRequest, Long> {
    Optional<CartAddRequest> findByCartIdAndRequestKey(final Long cartId, final String requestKey);

    void deleteByCartIdAndCreatedAtBefore(final Long cartId, final LocalDateTime threshold);
}
