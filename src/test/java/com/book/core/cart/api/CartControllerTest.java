package com.book.core.cart.api;

import com.book.common.config.security.UserIdMvcConfig;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.cart.api.converter.CartCommandConverter;
import com.book.core.cart.api.converter.CartResultConverter;
import com.book.core.cart.application.command.AddCartItemCommand;
import com.book.core.cart.application.command.DeleteCartItemCommand;
import com.book.core.cart.application.command.DeleteCartItemsCommand;
import com.book.core.cart.application.command.ModifyCartItemCommand;
import com.book.core.cart.application.service.CartService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;



@WebMvcTest(CartController.class)
@Import({CartCommandConverter.class, CartResultConverter.class, UserIdMvcConfig.class})
@ActiveProfiles("test")
class CartControllerTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    CartService cartService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void quantity가_누락되면_400을_응답하고_Service를_호출하지_않는다() throws Exception {
        authenticateAs(42L);

        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 상품_추가는_요청한_값으로_Command를_Service에_전달한다() throws Exception {
        authenticateAs(42L);

        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20,\"quantity\":3}"))
            .andExpect(status().isOk());

        verify(cartService).addCartItem(new AddCartItemCommand(42L, 20L, 3));
    }

    @Test
    void 상품_추가는_요청_키를_Command로_전달한다() throws Exception {
        authenticateAs(42L);

        mvc.perform(post("/api/v1/cart/items").header("Idempotency-Key", "add_Key-1").contentType(MediaType.APPLICATION_JSON)
            .content("{\"productId\":20,\"quantity\":3}")).andExpect(status().isOk());

        verify(cartService).addCartItem(new AddCartItemCommand(42L, 20L, 3, "add_Key-1"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "한글", "a b",
        "12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901"})
    void 잘못된_요청_키는_400을_응답하고_Service를_호출하지_않는다(final String requestKey) throws Exception {
        authenticateAs(42L);

        mvc.perform(post("/api/v1/cart/items").header("Idempotency-Key", requestKey).contentType(MediaType.APPLICATION_JSON)
            .content("{\"productId\":20,\"quantity\":3}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 상품_추가_시_재고가_부족하면_400과_재고_부족_오류_코드를_응답한다() throws Exception {
        authenticateAs(42L);
        doThrow(new CoreException(ErrorCode.INSUFFICIENT_PRODUCT_STOCK)).when(cartService).addCartItem(new AddCartItemCommand(42L, 20L, 3));

        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20,\"quantity\":3}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value("E8001"));
    }

    @Test
    void 잘못된_상품_ID는_400을_응답하고_Service를_호출하지_않는다() throws Exception {
        authenticateAs(42L);

        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":0,\"quantity\":1}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 잘못된_수량은_400을_응답하고_Service를_호출하지_않는다() throws Exception {
        authenticateAs(42L);

        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20,\"quantity\":0}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 최종_커밋의_낙관적_충돌은_409로_응답한다() throws Exception {
        authenticateAs(42L);
        doThrow(new ObjectOptimisticLockingFailureException("Cart", 42L)).when(cartService)
            .addCartItem(new AddCartItemCommand(42L, 20L, 3));
        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20,\"quantity\":3}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_CHANGE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"uk_cart_item_cart_product", "chat_requests.uk_chat_request_key"})
    void 알려진_중복_제약_경합만_409로_응답한다(final String key) throws Exception {
        authenticateAs(42L);
        final ConstraintViolationException cause =
            new ConstraintViolationException("database details", new SQLException("duplicate", "23000", 1062), key);
        doThrow(new DataIntegrityViolationException("database details", cause)).when(cartService)
            .addCartItem(new AddCartItemCommand(42L, 20L, 3));
        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20,\"quantity\":3}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_CHANGE"));
    }

    @Test
    void 관련_없는_DB_제약_실패는_409로_잘못_분류하지_않는다() throws Exception {
        authenticateAs(42L);
        final ConstraintViolationException cause =
            new ConstraintViolationException("database details", new SQLException("foreign key", "23000", 1452), "fk_cart_item_cart");
        doThrow(new DataIntegrityViolationException("database details", cause)).when(cartService)
            .addCartItem(new AddCartItemCommand(42L, 20L, 3));
        mvc.perform(post("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":20,\"quantity\":3}"))
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("E500"));
    }

    private void authenticateAs(final Long userId) {
        final Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").claim("sub", userId.toString()).issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @Test
    void 장바구니_상품_수량_변경은_JWT_회원_ID와_경로_ID와_수량을_Command로_전달한다() throws Exception {
        authenticateAs(42L);
        mvc.perform(put("/api/v1/cart/items/11").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":4}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        verify(cartService).modifyCartItem(new ModifyCartItemCommand(42L, 11L, 4));
    }

    @Test
    void 수량_0은_400을_응답하고_Service를_호출하지_않는다() throws Exception {
        authenticateAs(42L);
        mvc.perform(put("/api/v1/cart/items/11").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 수량이_500개를_초과하면_400을_응답하고_Service를_호출하지_않는다() throws Exception {
        authenticateAs(42L);
        mvc.perform(put("/api/v1/cart/items/11").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":501}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 재고가_부족하면_400과_재고_부족_오류_코드를_응답한다() throws Exception {
        authenticateAs(42L);
        doThrow(new CoreException(ErrorCode.INSUFFICIENT_PRODUCT_STOCK)).when(cartService)
            .modifyCartItem(new ModifyCartItemCommand(42L, 11L, 4));

        mvc.perform(put("/api/v1/cart/items/11").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":4}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value("E8001"));
    }

    @Test
    void 변경할_장바구니_상품이_없으면_404를_응답한다() throws Exception {
        authenticateAs(42L);
        doThrow(new CoreException(ErrorCode.CART_ITEM_NOT_FOUND)).when(cartService).modifyCartItem(new ModifyCartItemCommand(42L, 11L, 4));

        mvc.perform(put("/api/v1/cart/items/11").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":4}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value("E401"));
    }

    @Test
    void 변경_요청의_cartItemId가_양수가_아니면_400을_응답한다() throws Exception {
        authenticateAs(42L);
        mvc.perform(put("/api/v1/cart/items/0").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":4}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 단건_삭제는_JWT_회원_ID를_사용하고_userId_쿼리_값을_무시한다() throws Exception {
        authenticateAs(42L);

        mvc.perform(delete("/api/v1/cart/items/11").param("userId", "99")).andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true));

        verify(cartService).deleteCartItem(new DeleteCartItemCommand(42L, 11L));
    }

    @Test
    void 단건_삭제_요청의_cartItemId가_양수가_아니면_400을_응답한다() throws Exception {
        authenticateAs(42L);

        mvc.perform(delete("/api/v1/cart/items/0")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 삭제할_장바구니_상품이_없으면_404를_응답한다() throws Exception {
        authenticateAs(42L);
        doThrow(new CoreException(ErrorCode.CART_ITEM_NOT_FOUND)).when(cartService).deleteCartItem(new DeleteCartItemCommand(42L, 11L));

        mvc.perform(delete("/api/v1/cart/items/11")).andExpect(status().isNotFound()).andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.code").value("E401"));
    }

    @Test
    void 다건_삭제는_JWT_회원_ID와_요청_ID를_Command로_전달한다() throws Exception {
        authenticateAs(42L);

        mvc.perform(delete("/api/v1/cart/items").param("userId", "99").contentType(MediaType.APPLICATION_JSON)
            .content("{\"cartItemIds\":[11,12,11]}")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        verify(cartService).deleteCartItems(new DeleteCartItemsCommand(42L, List.of(11L, 12L, 11L)));
    }

    @Test
    void 다건_삭제_목록이_비어_있으면_400을_응답하고_Service를_호출하지_않는다() throws Exception {
        authenticateAs(42L);

        mvc.perform(delete("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"cartItemIds\":[]}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 다건_삭제_목록에_양수가_아닌_ID가_있으면_400을_응답한다() throws Exception {
        authenticateAs(42L);

        mvc.perform(delete("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"cartItemIds\":[11,0]}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(cartService);
    }

    @Test
    void 다건_삭제_대상_중_하나라도_없으면_404를_응답한다() throws Exception {
        authenticateAs(42L);
        doThrow(new CoreException(ErrorCode.CART_ITEM_NOT_FOUND)).when(cartService)
            .deleteCartItems(new DeleteCartItemsCommand(42L, List.of(11L, 12L)));

        mvc.perform(delete("/api/v1/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"cartItemIds\":[11,12]}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value("E401"));
    }
}
