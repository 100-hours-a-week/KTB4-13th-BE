package com.book.core.cart.infrastructure.persistence.repository;

import com.book.core.cart.application.port.CartAddRequestRepositoryPort;
import com.book.core.cart.domain.CartAddRequest;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CartAddRequestRepositoryAdapter implements CartAddRequestRepositoryPort {

    private final CartAddRequestJpaRepository jpaRepository;

    @Override
    public Optional<CartAddRequest> findByCartIdAndRequestKey(final Long cartId, final String requestKey) {
        return jpaRepository.findByCartIdAndRequestKey(cartId, requestKey);
    }

    @Override
    public CartAddRequest save(final CartAddRequest request) {
        return jpaRepository.save(request);
    }

    @Override
    public void deleteCreatedBefore(final Long cartId, final LocalDateTime threshold) {
        // 조회한 행을 ID로 지웁니다. 범위 조건 DELETE는 갭 잠금으로 다른 장바구니의 키 저장을 막습니다.
        jpaRepository.deleteByCartIdAndCreatedAtBefore(cartId, threshold);
    }
}
