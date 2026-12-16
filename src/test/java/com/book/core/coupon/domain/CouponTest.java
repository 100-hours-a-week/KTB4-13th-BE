package com.book.core.coupon.domain;

import static org.assertj.core.api.Assertions.assertThat;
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
        assertThat(percentCoupon("5000").discountAmount(new BigDecimal("100000"))).isEqualByComparingTo("5000");
        assertThat(percentCoupon("5000").discountAmount(new BigDecimal("50000"))).isEqualByComparingTo("5000");
        assertThat(percentCoupon("5000").discountAmount(new BigDecimal("40000"))).isEqualByComparingTo("4000");
        assertThat(coupon(CouponType.PERCENT_RATE, "0.10").discountAmount(new BigDecimal("1000000"))).isEqualByComparingTo("100000");
    }

    @Test
    void 최대_할인_금액은_정률_쿠폰의_양의_정수_원만_허용한다() {
        assertThat(newCoupon(CouponType.PERCENT_RATE, "0.10", new BigDecimal("5000")).maxDiscountAmount()).isEqualByComparingTo("5000");
        assertThat(newCoupon(CouponType.PERCENT_RATE, "0.10", null).maxDiscountAmount()).isNull();
        assertThatThrownBy(() -> newCoupon(CouponType.FIXED_AMOUNT, "3000", new BigDecimal("5000"))).isInstanceOfSatisfying(
            CoreException.class, (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        assertThatThrownBy(() -> newCoupon(CouponType.PERCENT_RATE, "0.10", BigDecimal.ZERO)).isInstanceOf(CoreException.class);
        assertThatThrownBy(() -> newCoupon(CouponType.PERCENT_RATE, "0.10", new BigDecimal("1000.50"))).isInstanceOf(CoreException.class);
    }

    @Test
    void 정액과_할인_없는_쿠폰은_최대_할인_금액을_적용하지_않는다() {
        assertThat(CouponType.FIXED_AMOUNT.discountAmount(new BigDecimal("3000"), new BigDecimal("18000"), new BigDecimal("1000")))
            .isEqualByComparingTo("3000");
        assertThat(CouponType.NONE.discountAmount(new BigDecimal("3000"), new BigDecimal("18000"), new BigDecimal("1000")))
            .isEqualByComparingTo("0");
    }

    private Coupon percentCoupon(final String maxDiscountAmount) {
        return new Coupon(1L, "쿠폰", CouponType.PERCENT_RATE, new BigDecimal("0.10"), 1L, BigDecimal.ZERO, new BigDecimal(maxDiscountAmount),
            now.plusDays(7), 100, 0, now.minusDays(1));
    }

    private Coupon newCoupon(final CouponType type, final String discount, final BigDecimal maxDiscountAmount) {
        return new Coupon("쿠폰", type, new BigDecimal(discount), 1L, BigDecimal.ZERO, maxDiscountAmount, now.plusDays(7), 100,
            now.minusDays(1));
    }

    private Coupon coupon(final CouponType type, final String discount) {
        return new Coupon(1L, "쿠폰", type, new BigDecimal(discount), 1L, BigDecimal.ZERO, null, now.plusDays(7), 100, 0, now.minusDays(1));
    }
}
