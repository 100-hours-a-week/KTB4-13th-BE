package com.book.core.product.api;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.book.common.config.security.UserIdMvcConfig;
import com.book.core.auth.infrastructure.security.JwtAuthenticationEntryPoint;
import com.book.core.auth.infrastructure.security.SecurityConfiguration;
import com.book.core.product.api.converter.ProductCommandConverter;
import com.book.core.product.api.converter.ProductResultConverter;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.service.ProductService;
import com.book.core.user.application.usecase.CheckUserRestrictionUseCase;
import com.book.support.config.WebCorsConfiguration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ProductController.class, properties = "product.admin.user-ids=42")
@Import({ProductCommandConverter.class, ProductResultConverter.class, UserIdMvcConfig.class, SecurityConfiguration.class,
    JwtAuthenticationEntryPoint.class, WebCorsConfiguration.class})
@ActiveProfiles("test")
class ProductControllerAdminTest {
    private static final String TOKEN = "test-token";
    private static final String PATH = "/admin-api/v1/products/{productId}";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private ProductService productService;
    @MockitoBean(name = "serviceJwtDecoder")
    private JwtDecoder decoder;
    @MockitoBean
    private CheckUserRestrictionUseCase checkUserRestrictionUseCase;

    @Test
    void 관리자는_상품을_비활성화한다() throws Exception {
        authenticate("42");

        mvc.perform(delete(PATH, 20).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)).andExpect(status().isNoContent());

        verify(productService).deactivateProduct(new DeactivateProductCommand(20L));
    }

    @Test
    void 상품_비활성화는_인증과_관리_권한을_요구한다() throws Exception {
        mvc.perform(delete(PATH, 20)).andExpect(status().isUnauthorized());
        authenticate("43");
        mvc.perform(delete(PATH, 20).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)).andExpect(status().isForbidden());

        verifyNoInteractions(productService);
    }

    @Test
    void 관리자가_양수가_아닌_상품_ID를_보내면_요청을_거절한다() throws Exception {
        authenticate("42");

        mvc.perform(delete(PATH, 0).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)).andExpect(status().isBadRequest());

        verifyNoInteractions(productService);
    }

    private void authenticate(final String userId) {
        final Instant now = Instant.now();
        final Jwt jwt =
            Jwt.withTokenValue(TOKEN).header("alg", "none").subject(userId).issuedAt(now).expiresAt(now.plusSeconds(60)).build();
        when(decoder.decode(TOKEN)).thenReturn(jwt);
    }
}
