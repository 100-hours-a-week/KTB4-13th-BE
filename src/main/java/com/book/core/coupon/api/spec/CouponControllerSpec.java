package com.book.core.coupon.api.spec;

import com.book.common.api.RequiresSecurity;
import com.book.core.coupon.api.request.CreateCouponRequest;
import com.book.core.coupon.api.response.CouponResponse;
import com.book.core.coupon.api.response.OwnedCouponResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestParam;

@Tag(name = "Coupon", description = "쿠폰 API")
public interface CouponControllerSpec {
    @Operation(summary = "쿠폰 생성", description = "발급에 필요한 정보로 쿠폰을 생성합니다. 생성된 쿠폰 정보를 반환합니다. "
        + "정률 쿠폰은 maxDiscountAmount로 양의 정수 원 단위 할인 상한을 둘 수 있고, 생략하면 상한이 없습니다. "
        + "정액 쿠폰에 지정하거나 양의 정수 원이 아니면 400을 반환합니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "쿠폰 생성 성공"),
        @ApiResponse(responseCode = "400", description = "쿠폰 요청 값이 올바르지 않음")})
    ResponseEntity<com.book.common.response.ApiResponse<CouponResponse>> create(@Valid final CreateCouponRequest request);

    @Operation(summary = "쿠폰 조회", description = "쿠폰 ID 목록으로 활성 쿠폰을 조회합니다. 만료 쿠폰도 포함하며, 존재하지 않거나 비활성인 ID는 결과에서 제외합니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "쿠폰 조회 성공"),
        @ApiResponse(responseCode = "400", description = "쿠폰 ID 목록이 누락되거나 올바르지 않음")})
    ResponseEntity<com.book.common.response.ApiResponse<List<CouponResponse>>> getCoupons(
        @Parameter(description = "쉼표로 구분한 쿠폰 ID 목록", required = true, example = "10,20") @RequestParam("ids")
        @NotEmpty final List<@NotNull @Positive Long> couponIds
    );

    @RequiresSecurity
    @Operation(summary = "쿠폰 발급", description = "활성 상태이고 발급 기간과 잔여 수량이 유효한 쿠폰을 인증된 회원에게 발급합니다.")
    @ApiResponses({@ApiResponse(responseCode = "202", description = "비동기 발급 접수 완료. 쿠폰함에는 DB 저장 이후 반영됩니다."),
        @ApiResponse(responseCode = "400", description = "잘못된 쿠폰 ID, 발급 기간이 아닌 쿠폰(E4000), 이미 발급한 쿠폰(E4001) 또는 발급 한도 초과(E4003)"),
        @ApiResponse(responseCode = "401", description = "인증 정보가 유효하지 않음"),
        @ApiResponse(responseCode = "503", description = "Redis 장애로 쿠폰 발급을 일시적으로 처리할 수 없음(COUPON_ISSUE_UNAVAILABLE). 발급되지 않았으며 다시 요청 가능")})
    ResponseEntity<com.book.common.response.ApiResponse<Void>> issue(
        @Parameter(hidden = true) final Long userId,
        @Parameter(description = "쿠폰 ID", required = true) @Positive final Long couponId
    );

    @RequiresSecurity
    @Operation(summary = "보유 쿠폰 조회", description = "인증된 회원의 활성 보유 쿠폰을 조회합니다. 만료 및 사용 완료 쿠폰도 포함합니다.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "보유 쿠폰 조회 성공"),
        @ApiResponse(responseCode = "401", description = "인증 정보가 유효하지 않음")})
    ResponseEntity<com.book.common.response.ApiResponse<List<OwnedCouponResponse>>> getOwnedCoupons(
        @Parameter(hidden = true) final Long userId
    );
}
