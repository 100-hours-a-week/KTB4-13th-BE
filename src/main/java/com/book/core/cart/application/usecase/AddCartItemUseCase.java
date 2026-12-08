package com.book.core.cart.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.cart.application.command.AddCartItemCommand;
import com.book.core.cart.application.port.CartAddRequestRepositoryPort;
import com.book.core.cart.application.port.CartItemRepositoryPort;
import com.book.core.cart.application.port.CartRepositoryPort;
import com.book.core.cart.domain.Cart;
import com.book.core.cart.domain.CartAddRequest;
import com.book.core.cart.domain.CartItem;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class AddCartItemUseCase {
    private static final int REQUEST_KEY_RETENTION_HOURS = 24;

    private final CartRepositoryPort cartRepository;
    private final CartItemRepositoryPort cartItemRepository;
    private final CartAddRequestRepositoryPort cartAddRequestRepository;
    private final GetProductDetailUseCase productDetailUseCase;

    @Transactional
    public void execute(final AddCartItemCommand command) {
        // 장바구니가 존재하지 않으면 예외 발생
        final Cart cart =
            cartRepository.findByUserIdForChange(command.userId()).orElseThrow(() -> new CoreException(ErrorCode.CART_NOT_FOUND));

        // 이미 처리한 요청이면 다시 담지 않는다
        if (command.requestKey() != null && !registerIfNew(cart.id(), command)) {
            return;
        }

        // 장바구니에서 같은 상품의 기존 항목을 찾는다
        final List<CartItem> cartItems = cartItemRepository.findAllByCartIdForChange(cart.id());
        final Optional<CartItem> found =
            cartItems.stream().filter((final CartItem item) -> item.productId().equals(command.productId())).findFirst();
        CartItem.validateQuantity(command.quantity());
        int quantity = command.quantity();
        if (found.isPresent() && found.get().isActive()) {
            quantity += found.get().quantity();
            CartItem.validateQuantity(quantity);
        }
        productDetailUseCase.validateAvailableStock(command.productId(), quantity);

        // 이미 존재하는 상품인지 확인
        if (found.isPresent()) {
            // 이미 존재하는 상품이면
            final CartItem cartItem = found.get();
            // 이미 삭제된 상품이면 활성화
            if (cartItem.isDeleted()) {
                // 장바구니에 추가할 수 있는지 확인
                final int cartItemCount = (int) cartItems.stream().filter(CartItem::isActive).count();
                cart.validateCanAddItem(cartItemCount);
                cartItem.active(); // 상품을 활성화
            }
            cartItem.applyQuantity(quantity);
            return;
        }
        // 새로 추가하는 상품이면, 장바구니에 추가할 수 있는지 확인
        final int cartItemCount = (int) cartItems.stream().filter(CartItem::isActive).count();
        cart.validateCanAddItem(cartItemCount); // 장바구니에 추가할 수 있는지 확인
        final CartItem cartItem = CartItem.from(cart.id(), command.productId(), command.quantity());
        cartItemRepository.save(cartItem);
    }

    // 새 키는 바로 저장한다. 이후 담기에 실패하면 트랜잭션과 함께 롤백되어 같은 키로 다시 요청할 수 있다
    private boolean registerIfNew(final Long cartId, final AddCartItemCommand command) {
        final Optional<CartAddRequest> processed =
            cartAddRequestRepository.findByCartIdAndRequestKey(cartId, command.requestKey());
        if (processed.isPresent()) {
            processed.get().validateSameInput(command.productId(), command.quantity());
            return false;
        }
        final LocalDateTime now = LocalDateTime.now();
        cartAddRequestRepository.deleteCreatedBefore(cartId, now.minusHours(REQUEST_KEY_RETENTION_HOURS));
        cartAddRequestRepository.save(new CartAddRequest(cartId, command.requestKey(), command.productId(), command.quantity(), now));
        return true;
    }
}
