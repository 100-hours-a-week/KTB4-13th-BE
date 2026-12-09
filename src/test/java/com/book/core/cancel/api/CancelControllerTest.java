package com.book.core.cancel.api;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.book.common.api.config.SwaggerConfig;
import com.book.common.config.security.UserIdMvcConfig;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.auth.infrastructure.security.JwtAuthenticationEntryPoint;
import com.book.core.auth.infrastructure.security.SecurityConfiguration;
import com.book.core.user.application.usecase.CheckUserRestrictionUseCase;
import com.book.core.cancel.api.converter.CancelCommandConverter;
import com.book.core.cancel.application.command.CancelCommand;
import com.book.core.cancel.application.command.PartialCancelCommand;
import com.book.core.cancel.application.service.CancelService;
import com.book.core.cancel.domain.CancelAction;
import com.book.core.cancel.domain.PartialCancelAction;
import com.book.support.config.WebCorsConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CancelController.class)
@Import({CancelCommandConverter.class, UserIdMvcConfig.class, SecurityConfiguration.class, JwtAuthenticationEntryPoint.class,
    WebCorsConfiguration.class, SwaggerConfig.class})
@ImportAutoConfiguration({SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class,
    MultipleOpenApiSupportConfiguration.class})
@ActiveProfiles("test")
class CancelControllerTest {
    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private CancelService cancelService;
    @MockitoBean(name = "serviceJwtDecoder")
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private CheckUserRestrictionUseCase checkUserRestrictionUseCase;

    @Test
    void 전체취소는_JWT회원과_주문키를_전달하고_참고처럼_빈_성공을_응답한다() throws Exception {
        authenticate();
        mvc.perform(post("/api/v1/cancel").header("Idempotency-Key", "request").header("Authorization", "Bearer test-token")
            .contentType(MediaType.APPLICATION_JSON).content("{\"orderKey\":\"order\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data").doesNotExist());
        verify(cancelService).cancel(new CancelCommand(42L, new CancelAction("order"), "request"));
    }

    @Test
    void 부분취소는_주문상품_ID와_Long_수량을_전달한다() throws Exception {
        authenticate();
        mvc.perform(post("/api/v1/partial-cancel").header("Idempotency-Key", "request").header("Authorization", "Bearer test-token")
            .contentType(MediaType.APPLICATION_JSON).content("{\"orderKey\":\"order\",\"orderItemId\":10,\"quantity\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data").doesNotExist());
        verify(cancelService).partialCancel(new PartialCancelCommand(42L, new PartialCancelAction("order", 10L, 2L), "request"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"orderKey\":\" \"}", "{\"orderKey\":\"order\",\"orderItemId\":10,\"quantity\":0}",
        "{\"orderKey\":\"order\",\"orderItemId\":0,\"quantity\":1}", "{\"orderKey\":\"order\",\"orderItemId\":10,\"quantity\":-1}"})
    void 잘못된_부분취소_입력은_HTTP에서_거부한다(final String body) throws Exception {
        authenticate();
        mvc.perform(post("/api/v1/partial-cancel").header("Idempotency-Key", "request").header("Authorization", "Bearer test-token")
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));
        verifyNoInteractions(cancelService);
    }

    @Test
    void 소유권_불일치는_참고의_NOT_FOUND_DATA_계약으로_응답한다() throws Exception {
        authenticate();
        doThrow(new CoreException(ErrorCode.NOT_FOUND_DATA)).when(cancelService)
            .cancel(new CancelCommand(42L, new CancelAction("other"), "request"));
        mvc.perform(post("/api/v1/cancel").header("Idempotency-Key", "request").header("Authorization", "Bearer test-token")
            .contentType(MediaType.APPLICATION_JSON).content("{\"orderKey\":\"other\"}")).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("E404"));
    }

    @Test
    void 인증이_없으면_전체와_부분취소를_거부한다() throws Exception {
        mvc.perform(post("/api/v1/cancel").contentType(MediaType.APPLICATION_JSON).content("{\"orderKey\":\"order\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/partial-cancel").contentType(MediaType.APPLICATION_JSON)
            .content("{\"orderKey\":\"order\",\"orderItemId\":10,\"quantity\":1}")).andExpect(status().isUnauthorized());
        verifyNoInteractions(cancelService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/cancel", "/api/v1/partial-cancel"})
    void 전체와_부분취소의_CORS_preflight는_Idempotency_Key를_허용한다(final String path) throws Exception {
        mvc.perform(options(path).header(HttpHeaders.ORIGIN, "http://localhost:5173")
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.POST.name())
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type, Idempotency-Key")).andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsStringIgnoringCase("Idempotency-Key")));
        verifyNoInteractions(cancelService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/cancel", "/api/v1/partial-cancel"})
    void 취소_요청키가_없으면_400을_반환한다(final String path) throws Exception {
        authenticate();
        mvc.perform(post(path).header("Authorization", "Bearer test-token").contentType(MediaType.APPLICATION_JSON)
            .content("{\"orderKey\":\"order\",\"orderItemId\":10,\"quantity\":1}")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));
        verifyNoInteractions(cancelService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "bad key", "key/one", "한글"})
    void 전체취소_요청키가_잘못되면_400을_반환한다(final String requestKey) throws Exception {
        authenticate();
        mvc.perform(post("/api/v1/cancel").header("Idempotency-Key", requestKey).header("Authorization", "Bearer test-token")
            .contentType(MediaType.APPLICATION_JSON).content("{\"orderKey\":\"order\"}")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));
        verifyNoInteractions(cancelService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "bad key", "key/one", "한글"})
    void 부분취소_요청키가_잘못되면_400을_반환한다(final String requestKey) throws Exception {
        authenticate();
        mvc.perform(post("/api/v1/partial-cancel").header("Idempotency-Key", requestKey).header("Authorization", "Bearer test-token")
            .contentType(MediaType.APPLICATION_JSON).content("{\"orderKey\":\"order\",\"orderItemId\":10,\"quantity\":1}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));
        verifyNoInteractions(cancelService);
    }

    @Test
    void OpenAPI는_취소_API와_인증계약을_노출하고_userId를_입력으로_노출하지_않는다() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/v1/cancel'].post.security[0].bearerAuth").exists())
            .andExpect(jsonPath("$.paths['/api/v1/cancel'].post.responses['401'].description").value("인증 정보가 유효하지 않습니다."))
            .andExpect(jsonPath("$.paths['/api/v1/cancel'].post.responses['403'].description").value("접근 권한이 없습니다."))
            .andExpect(jsonPath("$.paths['/api/v1/cancel'].post.parameters[0].name").value("Idempotency-Key"))
            .andExpect(jsonPath("$.paths['/api/v1/cancel'].post.parameters[0].required").value(true))
            .andExpect(jsonPath("$.paths['/api/v1/cancel'].post.parameters[0].schema.pattern").value("[A-Za-z0-9_-]{1,100}"))
            .andExpect(jsonPath("$.paths['/api/v1/partial-cancel'].post.parameters[0].required").value(true))
            .andExpect(jsonPath("$.paths['/api/v1/partial-cancel'].post.parameters[0].schema.pattern").value("[A-Za-z0-9_-]{1,100}"));
    }

    private void authenticate() {
        when(jwtDecoder.decode("test-token")).thenReturn(Jwt.withTokenValue("test-token").header("alg", "none").claim("sub", "42").build());
    }
}
