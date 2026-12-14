package com.book.core.auth.infrastructure.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.book.common.filter.RequestMdcFilter;
import com.book.core.auth.application.port.TokenIssuer;
import com.book.core.auth.infrastructure.security.JwtAuthenticationEntryPoint;
import com.book.core.auth.infrastructure.security.SecurityConfiguration;
import com.book.core.user.application.usecase.CheckUserRestrictionUseCase;
import com.book.support.config.WebCorsConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Map;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(SecurityIntegrationTest.ProtectedTestController.class)
@Import({SecurityConfiguration.class, JwtAuthenticationEntryPoint.class, JwtTokenConfiguration.class, JwtTokenIssuer.class,
    WebCorsConfiguration.class, SecurityIntegrationTest.ProtectedTestController.class})
@TestPropertySource(
    properties = {"auth.token.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZg==",
        "auth.token.access-token-expiration=1h", "auth.token.refresh-token-expiration=7d", "app.cors.allowed-origin=http://localhost:5173"})
class SecurityIntegrationTest {
    private static final Long USER_ID = 42L;
    private static final String FRONTEND_ORIGIN = "http://localhost:5173";
    private static final String SWAGGER_UI_INDEX_PATH = "/swagger-ui/index.html";
    private static final String SWAGGER_INITIALIZER_PATH = "/swagger-ui/swagger-initializer.js";
    private static final String OPENAPI_GENERAL_PATH = "/v3/api-docs/general";

    @Autowired
    MockMvc mvc;

    @Autowired
    TokenIssuer tokenIssuer;

    @MockitoBean
    CheckUserRestrictionUseCase checkUserRestrictionUseCase;

    @Autowired
    TokenProperties properties;

    @Autowired
    @Qualifier(JwtTokenConfiguration.TOKEN_JWT_ENCODER)
    JwtEncoder jwtEncoder;

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/auth/kakao/login", "/api/v1/auth/kakao/signup"})
    void Login과_Signup_endpoint는_Access_Token_없이_접근할_수_있다(final String path) throws Exception {
        mvc.perform(post(path)).andExpect(status().isOk());
    }

    @Test
    void 허용된_origin의_login_preflight에_credentials와_method와_header를_응답한다() throws Exception {
        mvc.perform(options("/api/v1/auth/kakao/login").header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.POST.name())
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, HttpHeaders.AUTHORIZATION + ", " + HttpHeaders.CONTENT_TYPE))
            .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND_ORIGIN))
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("POST")))
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("Authorization")))
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("Content-Type")));
    }

    @Test
    void 허용된_origin의_login_POST에_CORS_header를_응답한다() throws Exception {
        mvc.perform(post("/api/v1/auth/kakao/login").header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)).andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND_ORIGIN))
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }

    @Test
    void 허용되지_않은_origin의_preflight를_거부한다() throws Exception {
        mvc.perform(options("/api/v1/auth/kakao/login").header(HttpHeaders.ORIGIN, "http://malicious.example")
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.POST.name())
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, HttpHeaders.CONTENT_TYPE)).andExpect(status().isForbidden())
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
            .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @Test
    void 유효한_Access_Token으로_authenticated_SecurityContext와_userId를_만든다() throws Exception {
        final String accessToken = tokenIssuer.issue(USER_ID).accessToken();

        mvc.perform(get("/test/protected").header(HttpHeaders.AUTHORIZATION, bearer(accessToken))).andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(true)).andExpect(jsonPath("$.subject").value(USER_ID.toString()))
            .andExpect(jsonPath("$.userId").value(USER_ID));
    }

    @Test
    void 탈퇴_신청_회원의_유효한_Access_Token은_401을_응답한다() throws Exception {
        when(checkUserRestrictionUseCase.execute(USER_ID)).thenReturn(true);

        assertUnauthorized(tokenIssuer.issue(USER_ID).accessToken());
    }

    @Test
    void 인증된_API_응답에_캐시_저장_금지_헤더를_적용한다() throws Exception {
        final String accessToken = tokenIssuer.issue(USER_ID).accessToken();

        mvc.perform(get("/test/protected").header(HttpHeaders.AUTHORIZATION, bearer(accessToken))).andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, max-age=0, must-revalidate"));
    }

    @Test
    void Refresh_Token을_Bearer로_사용하면_401을_응답한다() throws Exception {
        final String refreshToken = tokenIssuer.issue(USER_ID).refreshToken();

        assertUnauthorized(refreshToken);
    }

    @Test
    void 만료된_Access_Token은_401을_응답한다() throws Exception {
        final Instant expiredIssuedAt = Instant.now().minus(Duration.ofHours(2));
        final JwtTokenIssuer expiredIssuer = new JwtTokenIssuer(jwtEncoder, properties, Clock.fixed(expiredIssuedAt, ZoneOffset.UTC));

        assertUnauthorized(expiredIssuer.issue(USER_ID).accessToken());
    }

    @Test
    void 잘못된_signature의_Access_Token은_401을_응답한다() throws Exception {
        final byte[] otherSecretBytes = new byte[64];
        Arrays.fill(otherSecretBytes, (byte) 1);
        final SecretKey otherSecretKey = new SecretKeySpec(otherSecretBytes, "HmacSHA512");
        final JwtEncoder otherEncoder = NimbusJwtEncoder.withSecretKey(otherSecretKey).algorithm(MacAlgorithm.HS512).build();
        final JwtTokenIssuer otherIssuer = new JwtTokenIssuer(otherEncoder, properties, Clock.systemUTC());

        assertUnauthorized(otherIssuer.issue(USER_ID).accessToken());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/items", "/api/v1/categories", "/api/v1/products/1", "/api/v1/products/1/coupon-price",
        "/api/v1/search?query=여행", "/api/v1/reviews", "/api/v1/reviews/count"})
    void 공개_조회_API는_Token_없이_Controller까지_도달한다(final String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("PUBLIC"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/items", "/api/v1/categories", "/api/v1/products/1", "/api/v1/products/1/coupon-price",
        "/api/v1/search?query=여행", "/api/v1/reviews", "/api/v1/reviews/count"})
    void 공개_조회_API는_유효한_Access_Token으로도_요청할_수_있다(final String path) throws Exception {
        final String accessToken = tokenIssuer.issue(USER_ID).accessToken();

        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(accessToken))).andExpect(status().isOk())
            .andExpect(jsonPath("$.result").value("PUBLIC"));
    }

    @Test
    void 공개_조회_API에_유효하지_않은_Access_Token을_보내면_기존처럼_401을_응답한다() throws Exception {
        mvc.perform(get("/api/v1/items").header(HttpHeaders.AUTHORIZATION, bearer("invalid-token"))).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("E401"));
    }

    @ParameterizedTest
    @ValueSource(strings = {SWAGGER_UI_INDEX_PATH, SWAGGER_INITIALIZER_PATH, OPENAPI_GENERAL_PATH})
    void Swagger와_OpenAPI_문서는_Token_없이_접근할_수_있다(final String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("PUBLIC_DOCUMENTATION"));
    }

    @ParameterizedTest
    @ValueSource(strings = {SWAGGER_UI_INDEX_PATH, SWAGGER_INITIALIZER_PATH, OPENAPI_GENERAL_PATH})
    void Swagger와_OpenAPI_문서_경로는_GET_이외에는_인증이_필요하다(final String path) throws Exception {
        mvc.perform(post(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("E401"));
    }

    @Test
    void 공개_조회_경로라도_GET이_아니면_Token_없이_요청할_수_없다() throws Exception {
        mvc.perform(post("/api/v1/items")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("E401"));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {"/api/v1/recommend/feed?surface=home", "/api/v1/cart", "/api/v1/orders", "/api/v1/user-addresses", "/api/v1/onboarding"})
    void 개인화와_사용자_데이터_API는_Token_없이_요청하면_401을_응답한다(final String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("E401"));
    }

    @Test
    void Token_없이_보호된_endpoint를_요청하면_401을_응답한다() throws Exception {
        final String requestId = "request-auth-123";
        final MvcResult result = mvc.perform(get("/test/protected").header(RequestMdcFilter.REQUEST_ID_HEADER, requestId))
            .andExpect(status().isUnauthorized()).andExpect(header().string(RequestMdcFilter.REQUEST_ID_HEADER, requestId))
            .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value("E401"))
            .andExpect(jsonPath("$.message").value("인증 정보가 유효하지 않습니다.")).andExpect(jsonPath("$.traceId").isNotEmpty()).andReturn();
        assertTraceIdMatchesRequestId(result);
    }

    @Test
    void 리뷰_조회도_잘못된_토큰을_익명으로_처리하지_않는다() throws Exception {
        mvc.perform(get("/api/v1/reviews").header(HttpHeaders.AUTHORIZATION, bearer("invalid-token"))).andExpect(status().isUnauthorized());
    }

    @Test
    void 리뷰_작성은_비로그인_요청을_거부한다() throws Exception {
        mvc.perform(post("/api/v1/reviews")).andExpect(status().isUnauthorized());
    }

    private void assertUnauthorized(final String token) throws Exception {
        final MvcResult result = mvc.perform(get("/test/protected").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isUnauthorized()).andExpect(header().exists(RequestMdcFilter.REQUEST_ID_HEADER))
            .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value("E401"))
            .andExpect(jsonPath("$.message").value("인증 정보가 유효하지 않습니다.")).andExpect(jsonPath("$.traceId").isNotEmpty()).andReturn();
        assertTraceIdMatchesRequestId(result);
    }

    private void assertTraceIdMatchesRequestId(final MvcResult result) throws Exception {
        final String bodyTraceId = new ObjectMapper().readTree(result.getResponse().getContentAsString()).get("traceId").asText();
        assertThat(result.getResponse().getHeader(RequestMdcFilter.REQUEST_ID_HEADER)).isEqualTo(bodyTraceId);
    }

    private String bearer(final String token) {
        return "Bearer " + token;
    }

    @RestController
    public static class ProtectedTestController {
        @PostMapping({"/api/v1/auth/{providerType}/login", "/api/v1/auth/{providerType}/signup"})
        Map<String, String> loginEndpoint() {
            return Map.of("result", "SUCCESS");
        }

        @GetMapping({"/api/v1/items", "/api/v1/categories", "/api/v1/products/{productId}",
            "/api/v1/products/{productId}/coupon-price", "/api/v1/search", "/api/v1/reviews", "/api/v1/reviews/count"})
        Map<String, String> publicReadEndpoint() {
            return Map.of("result", "PUBLIC");
        }

        @GetMapping({SWAGGER_UI_INDEX_PATH, SWAGGER_INITIALIZER_PATH, OPENAPI_GENERAL_PATH})
        Map<String, String> publicDocumentationEndpoint() {
            return Map.of("result", "PUBLIC_DOCUMENTATION");
        }

        @GetMapping("/test/protected")
        Map<String, Object> protectedEndpoint(final Authentication authentication) {
            final Jwt principal = (Jwt) authentication.getPrincipal();
            final Long userId = Long.valueOf(principal.getSubject());
            return Map.of("authenticated", authentication.isAuthenticated(), "subject", principal.getSubject(), "userId", userId);
        }
    }
}
