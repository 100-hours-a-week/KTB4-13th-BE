package com.book.core.cart.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.book.domain.Book;
import com.book.core.cart.application.command.AddCartItemCommand;
import com.book.core.cart.application.port.CartAddRequestRepositoryPort;
import com.book.core.cart.application.port.CartItemRepositoryPort;
import com.book.core.cart.application.port.CartRepositoryPort;
import com.book.core.cart.application.usecase.AddCartItemUseCase;
import com.book.core.cart.domain.Cart;
import com.book.core.cart.domain.CartAddRequest;
import com.book.core.cart.domain.CartItem;
import com.book.core.product.application.command.ProductListCursor;
import com.book.core.product.application.command.ProductListSort;
import com.book.core.product.application.port.ProductRepositoryPort;
import com.book.core.product.application.result.ProductListItem;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import com.book.core.product.domain.Product;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CartAddUseCaseTest {
    private final FakeCartRepository cartRepository = new FakeCartRepository();
    private final FakeCartItemRepository cartItemRepository = new FakeCartItemRepository();
    private final CartAddRequestRepositoryPort cartAddRequestRepository = mock();
    private final FakeProductRepository productRepository = new FakeProductRepository();
    private final AddCartItemUseCase useCase = new AddCartItemUseCase(cartRepository, cartItemRepository, cartAddRequestRepository);
    private final GetProductDetailUseCase productDetail = new GetProductDetailUseCase(productRepository);

    private void execute(final AddCartItemCommand command) {
        useCase.execute(command, productDetail::validateAvailableStock);
    }

    @Test
    void 장바구니가_없으면_찾을_수_없다는_오류를_반환한다() {
        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 2))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.CART_NOT_FOUND));
    }

    @Test
    void 기존_장바구니에_새_상품을_추가한다() {
        final Cart cart = new Cart(1L, 1L);
        cartRepository.cart = cart;

        execute(new AddCartItemCommand(1L, 20L, 2));

        assertThat(cartItemRepository.savedItem).satisfies(item -> {
            assertThat(item.productId()).isEqualTo(20L);
            assertThat(item.quantity()).isEqualTo(2);
        });
    }

    @Test
    void 활성_상품을_다시_추가하면_기존_수량에_누적한다() {
        final CartItem item = CartItem.from(1L, 20L, 2);
        cartRepository.cart = new Cart(1L, 1L);
        cartItemRepository.item = Optional.of(item);
        productRepository.product = product(3);

        execute(new AddCartItemCommand(1L, 20L, 1));

        assertThat(item.quantity()).isEqualTo(3);
        assertThat(cartItemRepository.savedItem).isNull();
    }

    @Test
    void 삭제된_상품을_다시_추가하면_요청_수량으로_활성화한다() {
        final Cart cart = new Cart(1L, 1L);
        final CartItem item = CartItem.from(1L, 20L, 2);
        item.delete();
        cartRepository.cart = cart;
        cartItemRepository.item = Optional.of(item);

        execute(new AddCartItemCommand(1L, 20L, 4));

        assertThat(item.quantity()).isEqualTo(4);
        assertThat(item.isActive()).isTrue();
    }

    @Test
    void 새_상품의_잘못된_수량은_상품을_추가하지_않는다() {
        final Cart cart = new Cart(1L, 1L);
        cartRepository.cart = cart;

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 501))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_CART_ITEM_QUANTITY));

        assertThat(cartItemRepository.savedItem).isNull();
    }

    @Test
    void 활성_상품이_30개면_새_상품을_추가하지_않는다() {
        final Cart cart = new Cart(1L, 1L);
        cartRepository.cart = cart;
        cartItemRepository.activeItemCount = 30;

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 21L, 1))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.CART_ITEM_LIMIT_EXCEEDED));

        assertThat(cartItemRepository.savedItem).isNull();
    }

    @Test
    void 활성_상품이_30개면_삭제된_상품을_복구하지_않는다() {
        final Cart cart = new Cart(1L, 1L);
        final CartItem item = CartItem.from(1L, 20L, 2);
        item.delete();
        cartRepository.cart = cart;
        cartItemRepository.item = Optional.of(item);
        cartItemRepository.activeItemCount = 30;

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 4))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.CART_ITEM_LIMIT_EXCEEDED));

        assertThat(item.isDeleted()).isTrue();
    }

    @Test
    void 요청_수량이_재고보다_많으면_새_상품을_추가하지_않는다() {
        cartRepository.cart = new Cart(1L, 1L);
        productRepository.product = product(2);

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 3))).isInstanceOfSatisfying(CoreException.class,
            exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INSUFFICIENT_PRODUCT_STOCK));

        assertThat(cartItemRepository.savedItem).isNull();
    }

    @Test
    void 합산_수량이_재고보다_많으면_기존_장바구니_상품을_변경하지_않는다() {
        final Cart cart = new Cart(1L, 1L);
        final CartItem item = CartItem.from(1L, 20L, 2);
        cartRepository.cart = cart;
        cartItemRepository.item = Optional.of(item);
        productRepository.product = product(2);

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 1))).isInstanceOfSatisfying(CoreException.class,
            exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INSUFFICIENT_PRODUCT_STOCK));

        assertThat(item.quantity()).isEqualTo(2);
        assertThat(item.isActive()).isTrue();
    }

    @Test
    void 합산_수량이_500개를_넘으면_기존_상품을_변경하지_않는다() {
        final CartItem item = CartItem.from(1L, 20L, 500);
        cartRepository.cart = new Cart(1L, 1L);
        cartItemRepository.item = Optional.of(item);
        productRepository.product = product(501);

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 1))).isInstanceOfSatisfying(CoreException.class,
            exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_CART_ITEM_QUANTITY));

        assertThat(item.quantity()).isEqualTo(500);
    }

    @Test
    void 상품이_없으면_장바구니를_변경하지_않는다() {
        final Cart cart = new Cart(1L, 1L);
        final CartItem item = CartItem.from(1L, 20L, 2);
        item.delete();
        cartRepository.cart = cart;
        cartItemRepository.item = Optional.of(item);
        productRepository.product = null;

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, 20L, 3))).isInstanceOfSatisfying(CoreException.class,
            exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.PRODUCT_NOT_FOUND));

        assertThat(item.quantity()).isEqualTo(2);
        assertThat(item.isDeleted()).isTrue();
    }

    @Test
    void 키가_없으면_요청_기록을_확인하지_않는다() {
        cartRepository.cart = new Cart(1L, 1L);

        execute(new AddCartItemCommand(1L, 20L, 2));

        verifyNoInteractions(cartAddRequestRepository);
    }

    @Test
    void 이미_처리한_키와_같은_입력이면_재고와_한도를_확인하지_않고_성공한다() {
        final CartItem item = CartItem.from(1L, 20L, 2);
        cartRepository.cart = new Cart(1L, 1L);
        cartItemRepository.item = Optional.of(item);
        cartItemRepository.activeItemCount = 30;
        productRepository.product = null;
        givenProcessedRequest();

        execute(new AddCartItemCommand(1L, 20L, 2, "key"));

        assertThat(item.quantity()).isEqualTo(2);
        assertThat(cartItemRepository.savedItem).isNull();
        verify(cartAddRequestRepository, never()).save(any());
    }

    @ParameterizedTest
    @CsvSource({"21, 2", "20, 3"})
    void 이미_처리한_키에_다른_상품이나_수량을_보내면_거부한다(final long productId, final int quantity) {
        cartRepository.cart = new Cart(1L, 1L);
        givenProcessedRequest();

        assertThatThrownBy(() -> execute(new AddCartItemCommand(1L, productId, quantity, "key")))
            .isInstanceOfSatisfying(CoreException.class,
                (final CoreException exception) -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));

        assertThat(cartItemRepository.savedItem).isNull();
    }

    private void givenProcessedRequest() {
        when(cartAddRequestRepository.findByCartIdAndRequestKey(1L, "key"))
            .thenReturn(Optional.of(new CartAddRequest(1L, "key", 20L, 2, LocalDateTime.now())));
    }

    private static Product product(final int stockQuantity) {
        final Book book = new Book(10L, null, null, "도서명", "작가", null, "출판사", "소설", LocalDate.of(2026, 1, 1), null);
        return new Product(20L, book, "상품명", null, new BigDecimal("20000.00"), new BigDecimal("18000.00"), new BigDecimal("12000.00"),
            stockQuantity);
    }

    private static final class FakeProductRepository implements ProductRepositoryPort {
        private Product product = product(500);

        @Override
        public List<Product> findByIds(final List<Long> productIds) {
            return List.of();
        }

        @Override
        public Optional<Product> findActiveById(final Long productId) {
            return Optional.ofNullable(product).filter(Product::isActive);
        }

        @Override
        public Optional<Product> findActiveByBookId(final Long bookId) {
            return Optional.empty();
        }

        @Override
        public List<Product> findActiveByBookIds(final List<Long> bookIds) {
            return List.of();
        }

        @Override
        public List<ProductListItem> findActiveProducts(
            final Long categoryId,
            final LocalDate publishedFrom,
            final LocalDate publishedTo,
            final ProductListSort sort,
            final ProductListCursor cursor,
            final int limit
        ) {
            return List.of();
        }
    }

    private static final class FakeCartRepository implements CartRepositoryPort {
        private Cart cart;

        @Override
        public Cart save(final Cart cart) {
            this.cart = cart;
            return cart;
        }

        @Override
        public Optional<Cart> findByUserIdForChange(final Long userId) {
            return Optional.ofNullable(cart);
        }

        @Override
        public Optional<Cart> findByUserId(final Long userId) {
            return Optional.ofNullable(cart);
        }
    }

    private static final class FakeCartItemRepository implements CartItemRepositoryPort {
        private Optional<CartItem> item = Optional.empty();
        private CartItem savedItem;
        private int activeItemCount;

        @Override
        public List<CartItem> findAllByCartIdForChange(final Long cartId) {
            final Stream<CartItem> activeItems =
                IntStream.range(0, activeItemCount).mapToObj((final int index) -> CartItem.from(cartId, 1000L + index, 1));
            return Stream.concat(activeItems, item.stream()).toList();
        }

        @Override
        public Optional<CartItem> findActiveByUserIdAndId(final Long userId, final Long cartItemId) {
            return Optional.empty();
        }

        @Override
        public List<CartItem> findActiveByUserIdAndIds(final Long userId, final List<Long> cartItemIds) {
            return List.of();
        }

        @Override
        public Optional<CartItem> findByCartIdAndProductId(final Long cartId, final Long productId) {
            return item;
        }

        @Override
        public CartItem save(final CartItem cartItem) {
            savedItem = cartItem;
            return cartItem;
        }

        @Override
        public int countActiveByCartId(final Long cartId) {
            return activeItemCount;
        }

        @Override
        public List<CartItem> findActiveByCartId(final Long cartId) {
            return List.of();
        }

        @Override
        public List<Long> findActiveUserIdsByProductId(final Long productId) {
            return List.of();
        }
    }
}
