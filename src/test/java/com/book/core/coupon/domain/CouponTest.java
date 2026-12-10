package com.book.core.coupon.domain;

import static org.assertj.core.api.Assertions.assertThat;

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

    private Coupon coupon(final CouponType type, final String discount) {
        return new Coupon(1L, "쿠폰", type, new BigDecimal(discount), 1L, BigDecimal.ZERO, now.plusDays(7), 100, 0, now.minusDays(1));
    }
}
