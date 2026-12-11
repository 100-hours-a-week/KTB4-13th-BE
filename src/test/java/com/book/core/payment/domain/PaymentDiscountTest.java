package com.book.core.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.domain.enums.CouponType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PaymentDiscountTest {
    @Test
    void 미입력_포인트의_마이너스_1은_결제액을_1_늘리지만_사용포인트는_0이다() {
        final PaymentDiscount discount = new PaymentDiscount(List.of(), BigDecimal.ZERO, -1L, BigDecimal.valueOf(-1));
        assertThat(discount.usePoint()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(discount.paidAmount(BigDecimal.valueOf(10000))).isEqualByComparingTo("10001");
    }

    @Test
    void 상품가격으로_최종금액이_소수이면_거절한다() {
        assertThatThrownBy(() -> PaymentDiscount.EMPTY.paidAmount(new BigDecimal("10.50"))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PAYMENT_AMOUNT_NOT_WHOLE_WON));
    }

    @Test
    void 정수인_소수표현_최종금액은_허용한다() {
        assertThat(PaymentDiscount.EMPTY.paidAmount(new BigDecimal("10.00"))).isEqualByComparingTo("10");
    }

    @Test
    void 비율할인액은_원_단위로_내림한다() {
        final PaymentCoupon coupon = new PaymentCoupon(10L, CouponType.PERCENT_RATE, new BigDecimal("0.10"), BigDecimal.ZERO, null,
            BigDecimal.valueOf(12345), Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, 10L, BigDecimal.ZERO);
        assertThat(discount.couponDiscountAmount()).isEqualByComparingTo("1234");
        assertThat(discount.paidAmount(BigDecimal.valueOf(12345))).isEqualByComparingTo("11111");
    }

    @Test
    void 할인없는_EMPTY는_원래_주문_금액을_유지한다() {
        assertThat(PaymentDiscount.EMPTY.paidAmount(BigDecimal.valueOf(10000))).isEqualByComparingTo("10000");
    }

    @Test
    void 정액_쿠폰과_포인트를_함께_차감한다() {
        final PaymentCoupon coupon =
            new PaymentCoupon(10L, CouponType.FIXED_AMOUNT, BigDecimal.valueOf(2000), BigDecimal.valueOf(5000), null,
                BigDecimal.valueOf(10000), Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.valueOf(5000), 10L, BigDecimal.valueOf(1200));
        assertThat(discount.couponDiscount()).isEqualByComparingTo("2000");
        assertThat(discount.usePoint()).isEqualByComparingTo("1200");
        assertThat(discount.paidAmount(BigDecimal.valueOf(10000))).isEqualByComparingTo("6800");
    }

    @Test
    void 비율_쿠폰은_대상_상품_금액에_곱하고_쿠폰할인_필드는_비율을_보존한다() {
        final PaymentCoupon coupon =
            new PaymentCoupon(10L, CouponType.PERCENT_RATE, new BigDecimal("0.10"), BigDecimal.ZERO, null, BigDecimal.valueOf(10000),
                Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, 10L, BigDecimal.ZERO);
        assertThat(discount.couponDiscount()).isEqualByComparingTo("0.10");
        assertThat(discount.paidAmount(BigDecimal.valueOf(10000))).isEqualByComparingTo("9000");
    }

    @Test
    void 체크아웃_후보에_없는_보유_쿠폰은_거부한다() {
        assertThatThrownBy(() -> new PaymentDiscount(List.of(), BigDecimal.TEN, 10L, BigDecimal.ZERO)).isInstanceOfSatisfying(
            CoreException.class, (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.OWNED_COUPON_INVALID));
    }

    @Test
    void 잔액을_초과한_포인트는_거부한다() {
        assertThatThrownBy(() -> new PaymentDiscount(List.of(), BigDecimal.TEN, -1L, BigDecimal.valueOf(11))).isInstanceOfSatisfying(
            CoreException.class, (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.POINT_EXCEEDS_BALANCE));
    }

    @Test
    void 최소_주문금액_미달은_거부하고_같은_금액은_허용한다() {
        final PaymentCoupon below =
            new PaymentCoupon(10L, CouponType.FIXED_AMOUNT, BigDecimal.ONE, BigDecimal.TEN, null, BigDecimal.valueOf(9), Set.of());
        final PaymentCoupon equal =
            new PaymentCoupon(10L, CouponType.FIXED_AMOUNT, BigDecimal.ONE, BigDecimal.TEN, null, BigDecimal.TEN, Set.of());
        assertThatThrownBy(() -> new PaymentDiscount(List.of(below), BigDecimal.ZERO, 10L, BigDecimal.ZERO).paidAmount(BigDecimal.TEN))
            .isInstanceOf(CoreException.class);
        assertThat(new PaymentDiscount(List.of(equal), BigDecimal.ZERO, 10L, BigDecimal.ZERO).paidAmount(BigDecimal.TEN))
            .isEqualByComparingTo("9");
    }

    @Test
    void 정률_쿠폰은_비대상_상품_금액을_할인하지_않는다() {
        final PaymentCoupon coupon =
            new PaymentCoupon(10L, CouponType.PERCENT_RATE, new BigDecimal("0.10"), BigDecimal.ZERO, null, BigDecimal.valueOf(10000),
                Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, 10L, BigDecimal.ZERO);
        assertThat(discount.couponDiscountAmount()).isEqualByComparingTo("1000");
        assertThat(discount.paidAmount(BigDecimal.valueOf(100000))).isEqualByComparingTo("99000");
    }

    @Test
    void 정액_쿠폰은_대상_상품_금액까지만_할인한다() {
        final PaymentCoupon coupon =
            new PaymentCoupon(10L, CouponType.FIXED_AMOUNT, BigDecimal.valueOf(5000), BigDecimal.ZERO, null, BigDecimal.valueOf(3000),
                Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, 10L, BigDecimal.ZERO);
        assertThat(discount.couponDiscountAmount()).isEqualByComparingTo("3000");
        assertThat(discount.paidAmount(BigDecimal.valueOf(93000))).isEqualByComparingTo("90000");
    }

    @Test
    void 정률_쿠폰_결제_할인액은_최대_할인_금액을_넘지_않는다() {
        final PaymentCoupon coupon = new PaymentCoupon(10L, CouponType.PERCENT_RATE, new BigDecimal("0.10"), BigDecimal.ZERO,
            BigDecimal.valueOf(5000), BigDecimal.valueOf(100000), Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, 10L, BigDecimal.ZERO);
        assertThat(discount.couponDiscountAmount()).isEqualByComparingTo("5000");
        assertThat(discount.paidAmount(BigDecimal.valueOf(100000))).isEqualByComparingTo("95000");
    }

    @Test
    void 최소_주문금액은_비대상_상품_금액으로_채우지_않는다() {
        final PaymentCoupon coupon =
            new PaymentCoupon(10L, CouponType.PERCENT_RATE, new BigDecimal("0.10"), BigDecimal.valueOf(15000), null,
                BigDecimal.valueOf(10000), Set.of());
        final PaymentDiscount discount = new PaymentDiscount(List.of(coupon), BigDecimal.ZERO, 10L, BigDecimal.ZERO);
        assertThatThrownBy(() -> discount.paidAmount(BigDecimal.valueOf(100000))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.OWNED_COUPON_MIN_AMOUNT_NOT_REACHED));
    }

    @Test
    void 음수_결제액은_거부하고_0원은_허용한다() {
        final PaymentDiscount discount = new PaymentDiscount(List.of(), BigDecimal.TEN, -1L, BigDecimal.TEN);
        assertThatThrownBy(() -> discount.paidAmount(BigDecimal.valueOf(9))).isInstanceOfSatisfying(CoreException.class,
            (final CoreException e) -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_AMOUNT));
        assertThat(discount.paidAmount(BigDecimal.TEN)).isEqualByComparingTo("0");
    }
}
