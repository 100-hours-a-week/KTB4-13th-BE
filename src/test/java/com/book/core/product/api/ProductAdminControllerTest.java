package com.book.core.product.api;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.book.core.auth.infrastructure.security.JwtAuthenticationEntryPoint;
import com.book.core.auth.infrastructure.security.SecurityConfiguration;
import com.book.core.product.api.converter.ProductAdminCommandConverter;
import com.book.core.book.application.command.DeactivateBookCommand;
import com.book.core.product.application.command.DeactivateProductCommand;
import com.book.core.product.application.service.ProductAdminService;
import com.book.core.user.application.usecase.CheckUserRestrictionUseCase;
import com.book.support.config.WebCorsConfiguration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ProductAdminController.class, properties = "product.admin.user-ids=42")
@Import({ProductAdminCommandConverter.class, SecurityConfiguration.class, JwtAuthenticationEntryPoint.class, WebCorsConfiguration.class})
@ActiveProfiles("test")
class ProductAdminControllerTest {
    private static final String TOKEN = "test-token";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private ProductAdminService service;
    @MockitoBean(name = "serviceJwtDecoder")
    private JwtDecoder decoder;
    @MockitoBean
    private CheckUserRestrictionUseCase checkUserRestrictionUseCase;

    @Test
    void 관리자는_상품을_비활성화한다() throws Exception {
        authenticate("42");

        mvc.perform(delete("/admin-api/v1/products/20").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
            .andExpect(status().isNoContent());

        verify(service).deactivateProduct(new DeactivateProductCommand(20L));
    }

    @Test
    void 관리자는_도서를_비활성화한다() throws Exception {
        authenticate("42");

        mvc.perform(delete("/admin-api/v1/books/30").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
            .andExpect(status().isNoContent());

        verify(service).deactivateBook(new DeactivateBookCommand(30L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin-api/v1/products/20", "/admin-api/v1/books/30"})
    void 두_비활성화_API는_인증과_관리_권한을_요구한다(final String path) throws Exception {
        mvc.perform(delete(path)).andExpect(status().isUnauthorized());
        authenticate("43");
        mvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin-api/v1/products/0", "/admin-api/v1/books/0"})
    void 관리자가_양수가_아닌_ID를_보내면_요청을_거절한다(final String path) throws Exception {
        authenticate("42");

        mvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)).andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    private void authenticate(final String userId) {
        final Instant now = Instant.now();
        final Jwt jwt =
            Jwt.withTokenValue(TOKEN).header("alg", "none").subject(userId).issuedAt(now).expiresAt(now.plusSeconds(60)).build();
        when(decoder.decode(TOKEN)).thenReturn(jwt);
    }
}
