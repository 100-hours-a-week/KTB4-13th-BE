package com.book.core.coupon.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class CouponTest {
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 9, 9, 0);

    @Test
    void 정액_쿠폰은_할인_금액만큼_할인한다() {
        assertThat(coupon(CouponType.FIXED_AMOUNT, "3000").discountAmount(new BigDecimal("18000"))).isEqualByComparingTo("3000");
    }

    @Test
    void 정률_쿠폰은_가격에_비율을_곱한_만큼_할인한다() {
        assertThat(coupon(CouponType.PERCENT_RATE, "0.10").discountAmount(new BigDecimal("18000"))).isEqualByComparingTo("1800");
    }

    @Test
    void 정률_쿠폰_할인액의_1원_미만은_버린다() {
        assertThat(coupon(CouponType.PERCENT_RATE, "0.10").discountAmount(new BigDecimal("12345"))).isEqualByComparingTo("1234");
    }

    @Test
    void 할인_없는_쿠폰은_할인하지_않는다() {
        assertThat(coupon(CouponType.NONE, "3000").discountAmount(new BigDecimal("18000"))).isEqualByComparingTo("0");
    }

    @Test
    void 정률_쿠폰_할인액은_최대_할인_금액을_넘지_않는다() {
        final Coupon coupon = coupon(CouponType.PERCENT_RATE, "0.10", new BigDecimal("5000"));
        assertThat(coupon.discountAmount(new BigDecimal("49990"))).isEqualByComparingTo("4999");
        assertThat(coupon.discountAmount(new BigDecimal("50000"))).isEqualByComparingTo("5000");
        assertThat(coupon.discountAmount(new BigDecimal("1000000"))).isEqualByComparingTo("5000");
    }

    @Test
    void 최대_할인_금액이_없으면_정률_할인액에_상한이_없다() {
        assertThat(coupon(CouponType.PERCENT_RATE, "0.10", null).discountAmount(new BigDecimal("1000000"))).isEqualByComparingTo("100000");
    }

    @Test
    void 최대_할인_금액은_정률_쿠폰에만_0보다_큰_값으로_둘_수_있다() {
        assertThatCode(() -> newCoupon(CouponType.PERCENT_RATE, new BigDecimal("5000"))).doesNotThrowAnyException();
        assertThatCode(() -> newCoupon(CouponType.PERCENT_RATE, null)).doesNotThrowAnyException();
        assertThatCode(() -> newCoupon(CouponType.FIXED_AMOUNT, null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> newCoupon(CouponType.FIXED_AMOUNT, new BigDecimal("5000"))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        assertThatThrownBy(() -> newCoupon(CouponType.PERCENT_RATE, BigDecimal.ZERO)).isInstanceOf(CoreException.class);
        assertThatThrownBy(() -> newCoupon(CouponType.PERCENT_RATE, new BigDecimal("-1"))).isInstanceOf(CoreException.class);
    }

    private Coupon coupon(final CouponType type, final String discount) {
        return coupon(type, discount, null);
    }

    private Coupon coupon(final CouponType type, final String discount, final BigDecimal maxDiscountAmount) {
        return new Coupon(1L, "쿠폰", type, new BigDecimal(discount), 1L, BigDecimal.ZERO, maxDiscountAmount, now.plusDays(7), 100, 0,
            now.minusDays(1));
    }

    private Coupon newCoupon(final CouponType type, final BigDecimal maxDiscountAmount) {
        return new Coupon("쿠폰", type, new BigDecimal("0.10"), 1L, BigDecimal.ZERO, maxDiscountAmount, now.plusDays(7), 100,
            now.minusDays(1));
    }
}
