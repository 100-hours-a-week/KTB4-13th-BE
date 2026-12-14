package com.book.core.product.api.response;

import com.book.core.product.application.result.ProductCouponPriceResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record ProductCouponPriceResponse(
    @Schema(description = "쿠폰을 적용하기 전 판매가. 상품 상세의 discountedPrice와 같습니다.") BigDecimal discountedPrice,
    @Schema(description = "쿠폰 1장을 적용한 가장 낮은 예상 결제 금액. 적용할 쿠폰이 없으면 discountedPrice와 같습니다.") BigDecimal couponAppliedPrice,
    @Schema(description = "선택된 쿠폰의 할인액. 적용할 쿠폰이 없으면 0입니다.") BigDecimal couponDiscountAmount,
    @Schema(description = "선택된 쿠폰 ID. 적용할 쿠폰이 없으면 null입니다.") Long couponId,
    @Schema(description = "선택된 쿠폰 이름. 적용할 쿠폰이 없으면 null입니다.") String couponName,
    @Schema(description = "true면 이미 받은 보유 쿠폰, false면 지금 받을 수 있는 쿠폰입니다. 적용할 쿠폰이 없으면 null입니다.") Boolean owned) {
    public static ProductCouponPriceResponse from(final ProductCouponPriceResult result) {
        return new ProductCouponPriceResponse(result.discountedPrice(), result.couponAppliedPrice(), result.discountAmount(),
            result.couponId(), result.couponName(), result.owned());
    }
}
