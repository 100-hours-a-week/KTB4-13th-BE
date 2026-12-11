package com.book.core.payment.domain;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public class PaymentDiscount {
    public static final PaymentDiscount EMPTY = new PaymentDiscount(List.of(), BigDecimal.ZERO, -1L, BigDecimal.ZERO);
    private final Long useOwnedCouponId;
    private final BigDecimal usePointAmount;
    private final CouponType couponType;
    private final BigDecimal couponDiscount;
    private final BigDecimal couponMinOrderAmount;
    private final BigDecimal couponMaxDiscountAmount;
    private final BigDecimal couponBaseAmount;
    private final Set<Long> couponTargetProductIds;
    private final BigDecimal usePoint;

    public PaymentDiscount(
        final List<PaymentCoupon> ownedCoupons,
        final BigDecimal pointBalance,
        final Long useOwnedCouponId,
        final BigDecimal usePointAmount
    ) {
        this.useOwnedCouponId = useOwnedCouponId;
        this.usePointAmount = usePointAmount;
        if (useOwnedCouponId > 0) {
            final PaymentCoupon ownedCoupon = ownedCoupons.stream().filter((final PaymentCoupon item) -> item.id().equals(useOwnedCouponId))
                .findFirst().orElseThrow(() -> new CoreException(ErrorCode.OWNED_COUPON_INVALID));
            couponType = ownedCoupon.type();
            couponDiscount = ownedCoupon.discount();
            couponMinOrderAmount = ownedCoupon.minOrderAmount();
            couponMaxDiscountAmount = ownedCoupon.maxDiscountAmount();
            couponBaseAmount = ownedCoupon.baseAmount();
            couponTargetProductIds = Set.copyOf(ownedCoupon.targetProductIds());
        } else {
            couponType = CouponType.NONE;
            couponDiscount = BigDecimal.ZERO;
            couponMinOrderAmount = BigDecimal.ZERO;
            couponMaxDiscountAmount = null;
            couponBaseAmount = BigDecimal.ZERO;
            couponTargetProductIds = Set.of();
        }
        if (usePointAmount.compareTo(BigDecimal.ZERO) > 0) {
            if (usePointAmount.compareTo(pointBalance) > 0) {
                throw new CoreException(ErrorCode.POINT_EXCEEDS_BALANCE);
            }
            usePoint = usePointAmount;
        } else {
            usePoint = BigDecimal.ZERO;
        }
    }

    /** 쿠폰 대상 상품 금액에 적용되는 실제 쿠폰 할인액을 반환한다. 할인액은 대상 상품 금액과 최대 할인 금액을 넘지 않는다. */
    public BigDecimal couponDiscountAmount() {
        return couponType.discountAmount(couponDiscount, couponBaseAmount, couponMaxDiscountAmount);
    }

    public BigDecimal paidAmount(final BigDecimal orderPrice) {
        if (couponBaseAmount.compareTo(couponMinOrderAmount) < 0) {
            throw new CoreException(ErrorCode.OWNED_COUPON_MIN_AMOUNT_NOT_REACHED);
        }
        final BigDecimal couponDiscountAmount = couponDiscountAmount();
        // NOTE: 미입력 usePoint=-1의 원값 계산은 참고 동작을 유지하기로 확정했다.
        final BigDecimal amount = orderPrice.subtract(couponDiscountAmount.add(usePointAmount));
        if (amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new CoreException(ErrorCode.PAYMENT_INVALID_AMOUNT);
        }
        if (amount.stripTrailingZeros().scale() > 0) {
            throw new CoreException(ErrorCode.PAYMENT_AMOUNT_NOT_WHOLE_WON);
        }
        return amount;
    }
}
