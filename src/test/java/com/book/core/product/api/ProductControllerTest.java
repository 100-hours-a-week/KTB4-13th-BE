package com.book.core.product.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.book.common.api.config.SwaggerConfig;
import com.book.common.config.security.UserIdMvcConfig;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.product.api.converter.ProductCommandConverter;
import com.book.core.product.api.converter.ProductResultConverter;
import com.book.core.product.application.command.GetProductCouponPriceCommand;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.application.result.ProductDetailWithoutStock;
import com.book.core.product.application.result.ProductCouponPriceResult;
import com.book.core.product.application.command.GetProductsCommand;
import com.book.core.product.application.command.ProductListSort;
import com.book.core.product.application.result.GetProductItemResult;
import com.book.core.product.application.result.GetProductsResult;
import com.book.core.product.application.service.ProductService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProductController.class)
@Import({ProductCommandConverter.class, ProductResultConverter.class, SwaggerConfig.class, UserIdMvcConfig.class})
@ImportAutoConfiguration({SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class,
    MultipleOpenApiSupportConfiguration.class})
@ActiveProfiles("test")
class ProductControllerTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProductService productService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 분리한_상세와_재고를_공개_API로_조회한다() throws Exception {
        authenticateAs(42L);
        when(productService.getProductDetail(any()))
            .thenReturn(new ProductDetailWithoutStock(
                new ProductDetail(20L, "상품명", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설", null, BigDecimal.TEN, BigDecimal.ONE),
                List.of(1L)));
        when(productService.getProductStock(any())).thenReturn(10);

        mvc.perform(get("/api/v1/products/{productId}", 20)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.productId").value(20)).andExpect(jsonPath("$.data.couponIds[0]").value(1))
            .andExpect(jsonPath("$.data.stockQuantity").doesNotExist());
        verify(productService).getProductDetail(new GetProductDetailCommand(20L, 42L));
        mvc.perform(get("/api/v1/products/{productId}/stock", 20)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.productId").value(20)).andExpect(jsonPath("$.data.stockQuantity").value(10));
    }

    @Test
    void 상품_상세를_명세_필드로_응답한다() throws Exception {
        when(productService.getProductDetail(any()))
            .thenReturn(new ProductDetailWithoutStock(new ProductDetail(20L, "상품명", "thumbnail.jpg", "작가", "출판사", LocalDate.of(2026, 1, 1),
                "소설", "마음을 다독이는 산문집", new BigDecimal("20000.00"), new BigDecimal("18000.00")), List.of(1L)));

        mvc.perform(get("/api/v1/products/{productId}", 20)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.productId").value(20)).andExpect(jsonPath("$.data.itemId").doesNotExist())
            .andExpect(jsonPath("$.data.itemName").value("상품명")).andExpect(jsonPath("$.data.thumbnailUrl").value("thumbnail.jpg"))
            .andExpect(jsonPath("$.data.author").value("작가")).andExpect(jsonPath("$.data.publisher").value("출판사"))
            .andExpect(jsonPath("$.data.publishedAt").value("2026-01-01")).andExpect(jsonPath("$.data.category").value("소설"))
            .andExpect(jsonPath("$.data.description").value("마음을 다독이는 산문집")).andExpect(jsonPath("$.data.salePrice").value(20000.00))
            .andExpect(jsonPath("$.data.discountedPrice").value(18000.00)).andExpect(jsonPath("$.data.reviewCount").value(0))
            .andExpect(jsonPath("$.data.reviewRate").value(0)).andExpect(jsonPath("$.data.stockQuantity").doesNotExist())
            .andExpect(jsonPath("$.data.couponIds[0]").value(1)).andExpect(jsonPath("$.data.coupons").doesNotExist());

        verify(productService).getProductDetail(new GetProductDetailCommand(20L));
    }

    @Test
    void 도서_소개가_없으면_description을_null로_응답한다() throws Exception {
        when(productService.getProductDetail(any()))
            .thenReturn(new ProductDetailWithoutStock(new ProductDetail(20L, "상품명", null, "작가", "출판사", LocalDate.of(2026, 1, 1), "소설",
                null, new BigDecimal("20000.00"), new BigDecimal("18000.00")), List.of()));

        mvc.perform(get("/api/v1/products/{productId}", 20)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.description").value(nullValue())).andExpect(jsonPath("$.data.category").value("소설"));
    }

    @Test
    void 존재하지_않는_상품은_E404를_응답한다() throws Exception {
        when(productService.getProductDetail(any())).thenThrow(new CoreException(ErrorCode.PRODUCT_NOT_FOUND));

        mvc.perform(get("/api/v1/products/20")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("E404"))
            .andExpect(jsonPath("$.message").value("상품을 찾을 수 없습니다."));
    }

    @Test
    void 양수가_아닌_상품_ID는_E400으로_응답하고_Service를_호출하지_않는다() throws Exception {
        mvc.perform(get("/api/v1/products/0")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(productService);
    }

    @Test
    void 숫자가_아닌_상품_ID는_E400으로_응답하고_Service를_호출하지_않는다() throws Exception {
        mvc.perform(get("/api/v1/products/not-a-number")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(productService);
    }

    @Test
    void 저장소_오류는_E500으로_응답한다() throws Exception {
        when(productService.getProductDetail(any())).thenThrow(new IllegalStateException("database detail"));

        mvc.perform(get("/api/v1/products/20")).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("E500"))
            .andExpect(jsonPath("$.message").value("알 수 없는 오류가 발생했습니다."));
    }

    @Test
    void 상품_목록을_명세_필드로_응답한다() throws Exception {
        when(productService.getProducts(any())).thenReturn(GetProductsResult.of(List.of(new GetProductItemResult(101L, "상품명",
            "thumbnail.jpg", "작가", new BigDecimal("20000.00"), new BigDecimal("18000.00"), 0L, 0L, BigDecimal.ZERO)), "101"));

        mvc.perform(get("/api/v1/items").queryParam("categoryId", "7").queryParam("sort", "createdAt").queryParam("cursor", "102")
            .queryParam("limit", "1")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.items[0].itemId").value(101)).andExpect(jsonPath("$.data.items[0].itemName").value("상품명"))
            .andExpect(jsonPath("$.data.items[0].thumbnailUrl").value("thumbnail.jpg"))
            .andExpect(jsonPath("$.data.items[0].author").value("작가")).andExpect(jsonPath("$.data.items[0].salePrice").value(20000.00))
            .andExpect(jsonPath("$.data.items[0].discountedPrice").value(18000.00))
            .andExpect(jsonPath("$.data.items[0].orderCount").value(0)).andExpect(jsonPath("$.data.items[0].reviewCount").value(0))
            .andExpect(jsonPath("$.data.items[0].reviewRate").value(0)).andExpect(jsonPath("$.data.nextCursor").value("101"));

        final var commandCaptor = ArgumentCaptor.forClass(GetProductsCommand.class);
        verify(productService).getProducts(commandCaptor.capture());
        assertThat(commandCaptor.getValue().categoryId()).isEqualTo(7L);
        assertThat(commandCaptor.getValue().sort()).isEqualTo(ProductListSort.CREATED_AT);
        assertThat(commandCaptor.getValue().cursor().productId()).isEqualTo(102L);
        assertThat(commandCaptor.getValue().limit()).isEqualTo(1);
    }

    @Test
    void 인기순_정렬과_복합_커서를_서비스에_전달한다() throws Exception {
        final String cursor = Base64.getUrlEncoder().withoutPadding().encodeToString("12:3:8.125:102".getBytes(StandardCharsets.UTF_8));
        when(productService.getProducts(any())).thenReturn(GetProductsResult.of(List.of(), null));

        mvc.perform(get("/api/v1/items").queryParam("sort", "POPULARITY").queryParam("cursor", cursor)).andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true));

        final var commandCaptor = ArgumentCaptor.forClass(GetProductsCommand.class);
        verify(productService).getProducts(commandCaptor.capture());
        assertThat(commandCaptor.getValue().sort()).isEqualTo(ProductListSort.POPULARITY);
        assertThat(commandCaptor.getValue().cursor().salesQuantity()).isEqualTo(12L);
        assertThat(commandCaptor.getValue().cursor().reviewCount()).isEqualTo(3L);
        assertThat(commandCaptor.getValue().cursor().reviewRate()).isEqualByComparingTo("8.125");
        assertThat(commandCaptor.getValue().cursor().productId()).isEqualTo(102L);
    }

    @Test
    void 상품이_없으면_빈_목록을_응답한다() throws Exception {
        when(productService.getProducts(any())).thenReturn(GetProductsResult.of(List.of(), null));

        mvc.perform(get("/api/v1/items")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.items").isArray()).andExpect(jsonPath("$.data.items").isEmpty());

        final var commandCaptor = ArgumentCaptor.forClass(GetProductsCommand.class);
        verify(productService).getProducts(commandCaptor.capture());
        assertThat(commandCaptor.getValue().sort()).isEqualTo(ProductListSort.CREATED_AT);
        assertThat(commandCaptor.getValue().cursor()).isNull();
    }

    @Test
    void 양수가_아닌_카테고리와_페이지_크기는_E400이다() throws Exception {
        mvc.perform(get("/api/v1/items").queryParam("categoryId", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/items").queryParam("limit", "0")).andExpect(status().isBadRequest());

        verifyNoInteractions(productService);
    }

    @Test
    void 숫자가_아닌_커서는_E400이다() throws Exception {
        mvc.perform(get("/api/v1/items").queryParam("cursor", "not-a-number")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(productService);
    }

    @Test
    void 지원하지_않는_정렬과_인기순_커서는_E400이다() throws Exception {
        mvc.perform(get("/api/v1/items").queryParam("sort", "unknown")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));
        mvc.perform(get("/api/v1/items").queryParam("sort", "POPULARITY").queryParam("cursor", "MTI6MTAy"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(productService);
    }

    @Test
    void 출간일_범위를_카테고리_인기순_조건과_함께_서비스에_전달한다() throws Exception {
        when(productService.getProducts(any())).thenReturn(GetProductsResult.of(List.of(), null));

        mvc.perform(get("/api/v1/items").queryParam("categoryId", "7").queryParam("sort", "POPULARITY")
            .queryParam("publishedFrom", "2025-01-01").queryParam("publishedTo", "2025-12-31")).andExpect(status().isOk());

        final var commandCaptor = ArgumentCaptor.forClass(GetProductsCommand.class);
        verify(productService).getProducts(commandCaptor.capture());
        assertThat(commandCaptor.getValue().categoryId()).isEqualTo(7L);
        assertThat(commandCaptor.getValue().sort()).isEqualTo(ProductListSort.POPULARITY);
        assertThat(commandCaptor.getValue().publishedFrom()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(commandCaptor.getValue().publishedTo()).isEqualTo(LocalDate.of(2025, 12, 31));
    }

    @Test
    void 출간일은_시작일이나_종료일_하나만_지정하거나_같은_날짜로_지정할_수_있다() throws Exception {
        when(productService.getProducts(any())).thenReturn(GetProductsResult.of(List.of(), null));

        mvc.perform(get("/api/v1/items").queryParam("publishedFrom", "2025-01-01")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/items").queryParam("publishedTo", "2025-12-31")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/items").queryParam("publishedFrom", "2025-06-01").queryParam("publishedTo", "2025-06-01"))
            .andExpect(status().isOk());

        final var commandCaptor = ArgumentCaptor.forClass(GetProductsCommand.class);
        verify(productService, times(3)).getProducts(commandCaptor.capture());
        assertThat(commandCaptor.getAllValues()).extracting(GetProductsCommand::publishedFrom, GetProductsCommand::publishedTo)
            .containsExactly(tuple(LocalDate.of(2025, 1, 1), null), tuple(null, LocalDate.of(2025, 12, 31)),
                tuple(LocalDate.of(2025, 6, 1), LocalDate.of(2025, 6, 1)));
    }

    @Test
    void 출간일_시작일이_종료일보다_늦거나_날짜_형식이_아니면_E400이다() throws Exception {
        mvc.perform(get("/api/v1/items").queryParam("publishedFrom", "2025-12-31").queryParam("publishedTo", "2025-01-01"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));
        mvc.perform(get("/api/v1/items").queryParam("publishedFrom", "2025/01/01")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("E400"));

        verifyNoInteractions(productService);
    }

    @Test
    void 상품_상세와_목록_명세가_OpenAPI에_노출된다() throws Exception {
        mvc.perform(get("/v3/api-docs/general")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}'].get.summary").value("상품 상세 조회"))
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}'].get.parameters[0].name").value("productId"))
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}'].get.security").doesNotExist())
            .andExpect(jsonPath("$.components.schemas.ProductDetailResponse.properties.couponIds.type").value("array"))
            .andExpect(jsonPath("$.components.schemas.ProductDetailResponse.properties.couponIds.items.type").value("integer"))
            .andExpect(jsonPath("$.components.schemas.ProductDetailResponse.properties.coupons").doesNotExist())
            .andExpect(jsonPath("$.components.schemas.ProductDetailResponse.properties.stockQuantity").doesNotExist())
            .andExpect(jsonPath("$.paths['/api/v2/products/{productId}']").doesNotExist())
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}/coupon-price'].get.summary").value("상품 쿠폰 적용가 조회"))
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}/coupon-price'].get.parameters.length()").value(1))
            .andExpect(jsonPath("$.paths['/api/v1/products/{productId}/coupon-price'].get.parameters[0].name").value("productId"))
            .andExpect(jsonPath("$.components.schemas.ProductCouponPriceResponse.properties.couponAppliedPrice").exists())
            .andExpect(jsonPath("$.components.schemas.ProductCouponPriceResponse.properties.owned").exists())
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.summary").value("상품 목록 조회"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.parameters[0].name").value("categoryId"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.parameters[1].name").value("sort"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.parameters[2].name").value("cursor"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.parameters[3].name").value("limit"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.parameters[4].name").value("publishedFrom"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.parameters[5].name").value("publishedTo"))
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/items'].get.security").doesNotExist());
    }

    @Test
    void 목록_저장소_오류는_E500으로_응답한다() throws Exception {
        when(productService.getProducts(any())).thenThrow(new IllegalStateException("database list"));

        mvc.perform(get("/api/v1/items")).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("E500"))
            .andExpect(jsonPath("$.message").value("알 수 없는 오류가 발생했습니다."));
    }

    @Test
    void 로그인_사용자의_쿠폰_적용가를_명세_필드로_응답한다() throws Exception {
        authenticateAs(42L);
        when(productService.getCouponPrice(new GetProductCouponPriceCommand(20L, 42L))).thenReturn(new ProductCouponPriceResult(
            new BigDecimal("18000.00"), new BigDecimal("16200.00"), new BigDecimal("1800.00"), 10L, "상품 쿠폰", true));

        mvc.perform(get("/api/v1/products/{productId}/coupon-price", 20)).andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data.discountedPrice").value(18000.00))
            .andExpect(jsonPath("$.data.couponAppliedPrice").value(16200.00))
            .andExpect(jsonPath("$.data.couponDiscountAmount").value(1800.00)).andExpect(jsonPath("$.data.couponId").value(10))
            .andExpect(jsonPath("$.data.couponName").value("상품 쿠폰")).andExpect(jsonPath("$.data.owned").value(true));
    }

    @Test
    void 비로그인_사용자도_쿠폰_적용가를_조회하고_쿠폰이_없으면_쿠폰_필드는_null이다() throws Exception {
        when(productService.getCouponPrice(new GetProductCouponPriceCommand(20L, null)))
            .thenReturn(ProductCouponPriceResult.withoutCoupon(new BigDecimal("18000.00")));

        mvc.perform(get("/api/v1/products/{productId}/coupon-price", 20)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.couponAppliedPrice").value(18000.00)).andExpect(jsonPath("$.data.couponDiscountAmount").value(0))
            .andExpect(jsonPath("$.data.couponId").value(nullValue())).andExpect(jsonPath("$.data.couponName").value(nullValue()))
            .andExpect(jsonPath("$.data.owned").value(nullValue()));
    }

    @Test
    void 없는_상품의_쿠폰_적용가는_E404이다() throws Exception {
        when(productService.getCouponPrice(any())).thenThrow(new CoreException(ErrorCode.PRODUCT_NOT_FOUND));

        mvc.perform(get("/api/v1/products/20/coupon-price")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("E404"));
    }

    @Test
    void 쿠폰_적용가의_상품_ID가_양수가_아니면_E400이다() throws Exception {
        mvc.perform(get("/api/v1/products/0/coupon-price")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("E400"));
        verifyNoInteractions(productService);
    }

    private void authenticateAs(final Long userId) {
        final Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").claim("sub", userId.toString()).issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
