package com.book.core.product.api.spec;

import com.book.common.api.RequiresSecurity;
import com.book.core.product.api.response.ProductCouponPriceResponse;
import com.book.core.product.api.response.ProductDetailResponse;
import com.book.core.product.api.response.ProductDetailWithoutStockResponse;
import com.book.core.product.api.response.ProductListResponse;
import com.book.core.product.api.response.ProductStockResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Tag(name = "Product", description = "상품 API")
public interface ProductControllerSpec {
    @Operation(summary = "상품 상세 조회",
        description = "상품 식별자로 활성 상품의 상세 정보를 조회합니다. 도서 소개가 없으면 description은 null입니다. "
            + "couponIds는 관련 활성 쿠폰의 ID이며 만료 쿠폰도 포함합니다. 상세 정보는 GET /api/v1/coupons?ids=...로 조회합니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "상품 상세 조회 성공"),
        @ApiResponse(responseCode = "400", description = "요청이 올바르지 않음"), @ApiResponse(responseCode = "404", description = "상품을 찾을 수 없음"),
        @ApiResponse(responseCode = "500", description = "알 수 없는 오류")})
    ResponseEntity<com.book.common.response.ApiResponse<ProductDetailResponse>> getProductDetail(
        @Parameter(in = ParameterIn.PATH, required = true, example = "1") @Positive @PathVariable("productId") final Long productId
    );

    @Operation(summary = "재고를 제외한 상품 상세 조회")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "상품 상세 조회 성공"),
        @ApiResponse(responseCode = "404", description = "상품을 찾을 수 없음")})
    ResponseEntity<com.book.common.response.ApiResponse<ProductDetailWithoutStockResponse>> getProductDetailWithoutStock(
        @Parameter(in = ParameterIn.PATH, required = true, example = "1") @Positive @PathVariable("productId") final Long productId
    );

    @Operation(summary = "상품 가용 재고 조회", description = "상품과 도서의 활성 상태를 확인하고 화면 표시용 가용 수량을 반환합니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "가용 재고 조회 성공"),
        @ApiResponse(responseCode = "404", description = "상품을 찾을 수 없음")})
    ResponseEntity<com.book.common.response.ApiResponse<ProductStockResponse>> getProductStock(
        @Parameter(in = ParameterIn.PATH, required = true, example = "1") @Positive @PathVariable("productId") final Long productId
    );

    @RequiresSecurity
    @Operation(summary = "상품 비활성화", description = "관리자가 상품을 비활성화하고 상품 상세·재고·인기순 목록 캐시를 지웁니다. 같은 요청을 다시 보내도 결과가 같습니다.")
    @ApiResponses({@ApiResponse(responseCode = "204", description = "상품 비활성화 완료"),
        @ApiResponse(responseCode = "400", description = "요청이 올바르지 않음"), @ApiResponse(responseCode = "401", description = "인증 필요"),
        @ApiResponse(responseCode = "403", description = "관리자가 아님"), @ApiResponse(responseCode = "404", description = "상품을 찾을 수 없음"),
        @ApiResponse(responseCode = "503", description = "비활성화는 완료됐지만 캐시를 지우지 못함. 같은 요청으로 다시 시도")})
    ResponseEntity<Void> deactivateProduct(
        @Parameter(in = ParameterIn.PATH, required = true, example = "1") @Positive @PathVariable("productId") final Long productId
    );

    @Operation(summary = "상품 쿠폰 적용가 조회",
        description = "상품 1개를 지금 주문할 때 쿠폰 1장으로 얻을 수 있는 가장 낮은 예상 결제 금액을 조회합니다. 로그인 없이 호출할 수 있습니다. "
            + "로그인 사용자는 보유 쿠폰과 받을 수 있는 쿠폰을, 비로그인 사용자는 받을 수 있는 쿠폰만 계산합니다. "
            + "판매가가 최소 주문 금액보다 낮은 쿠폰은 제외하며, 할인액은 판매가를 넘지 않습니다. "
            + "할인액이 같으면 보유 쿠폰, 사용 기간이 먼저 끝나는 쿠폰, 쿠폰 ID가 작은 쿠폰 순으로 고릅니다. "
            + "참고용 표시값이며 실제 결제 금액은 결제 시점에 다시 계산합니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "쿠폰 적용가 조회 성공"),
        @ApiResponse(responseCode = "400", description = "요청이 올바르지 않음"), @ApiResponse(responseCode = "404", description = "상품을 찾을 수 없음"),
        @ApiResponse(responseCode = "500", description = "알 수 없는 오류")})
    ResponseEntity<com.book.common.response.ApiResponse<ProductCouponPriceResponse>> getCouponPrice(
        @Parameter(hidden = true) final Long userId,
        @Parameter(in = ParameterIn.PATH, required = true, example = "1") @Positive @PathVariable("productId") final Long productId
    );

    @Operation(summary = "상품 목록 조회",
        description = "활성 상품을 cursor 방식으로 조회합니다. sort=POPULARITY는 전체 기간 결제된 주문 상품 수량 합계 DESC, "
            + "활성 리뷰 수 DESC, 활성 리뷰 평균 평점 DESC, 상품 ID DESC 순으로 정렬합니다. 집계가 없는 지표는 0이며 재고는 반영하지 않습니다. "
            + "인기 집계는 애플리케이션 시작 시와 이후 매시간 갱신되며, 갱신 실패 시 마지막 성공 집계를 사용합니다. "
            + "갱신 후 등록된 상품은 다음 성공 갱신부터 인기순 목록에 포함됩니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "상품 목록 조회 성공"),
        @ApiResponse(responseCode = "400", description = "요청이 올바르지 않음"), @ApiResponse(responseCode = "500", description = "알 수 없는 오류")})
    ResponseEntity<com.book.common.response.ApiResponse<ProductListResponse>> getProducts(
        @Parameter(in = ParameterIn.QUERY, example = "7") @Positive
        @RequestParam(value = "categoryId", required = false) final Long categoryId,
        @Parameter(in = ParameterIn.QUERY, description = "createdAt 또는 POPULARITY. 생략하면 createdAt입니다.", example = "POPULARITY",
            schema = @Schema(allowableValues = {"createdAt", "POPULARITY"}, defaultValue = "createdAt"))
        @RequestParam(value = "sort", required = false) final String sort,
        @Parameter(in = ParameterIn.QUERY,
            description = "createdAt 정렬은 상품 ID 문자열, POPULARITY 정렬은 현재 응답의 nextCursor 값을 전달합니다. 이전 2키 커서는 첫 페이지부터 다시 조회합니다.")
        @RequestParam(value = "cursor", required = false) final String cursor,
        @Parameter(in = ParameterIn.QUERY, example = "20") @Positive @RequestParam(value = "limit", required = false) final Integer limit,
        @Parameter(in = ParameterIn.QUERY, description = "출간일 시작(yyyy-MM-dd, 포함). 생략하면 하한 없이 조회합니다.", example = "2025-01-01")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        @RequestParam(value = "publishedFrom", required = false) final LocalDate publishedFrom,
        @Parameter(in = ParameterIn.QUERY, description = "출간일 종료(yyyy-MM-dd, 포함). 생략하면 상한 없이 조회합니다. publishedFrom보다 이르면 400입니다.",
            example = "2025-12-31")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @RequestParam(value = "publishedTo", required = false) final LocalDate publishedTo
    );
}
