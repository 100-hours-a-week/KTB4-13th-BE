package com.book.core.coupon.domain;

import com.book.common.domain.BaseEntity;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.domain.enums.CouponType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Entity
@Table(name = "coupon")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Accessors(fluent = true)
public class Coupon extends BaseEntity {
    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CouponType type;

    @Column(nullable = false, precision = 38, scale = 2)
    private BigDecimal discount;

    @Column(name = "max_use_count", nullable = false)
    private long maxUseCount;

    @Column(name = "min_order_amount", nullable = false, precision = 38, scale = 2)
    private BigDecimal minOrderAmount;

    @Column(name = "max_discount_amount", precision = 38, scale = 2)
    private BigDecimal maxDiscountAmount;

    @Column(name = "expired_at", nullable = false)
    private LocalDateTime expiredAt;

    @Column(name = "total_quantity", nullable = false)
    private int totalQuantity;

    @Column(name = "issued_quantity", nullable = false)
    private int issuedQuantity;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    public Coupon(
        final Long id,
        final String name,
        final CouponType type,
        final BigDecimal discount,
        final long maxUseCount,
        final BigDecimal minOrderAmount,
        final BigDecimal maxDiscountAmount,
        final LocalDateTime expiredAt,
        final int totalQuantity,
        final int issuedQuantity,
        final LocalDateTime startsAt
    ) {
        super(id);
        this.name = name;
        this.type = type;
        this.discount = discount;
        this.maxUseCount = maxUseCount;
        this.minOrderAmount = minOrderAmount;
        this.maxDiscountAmount = maxDiscountAmount;
        this.expiredAt = expiredAt;
        this.totalQuantity = totalQuantity;
        this.issuedQuantity = issuedQuantity;
        this.startsAt = startsAt;
    }

    public Coupon(
        final String name,
        final CouponType type,
        final BigDecimal discount,
        final long maxUseCount,
        final BigDecimal minOrderAmount,
        final BigDecimal maxDiscountAmount,
        final LocalDateTime expiredAt,
        final int totalQuantity,
        final LocalDateTime startsAt
    ) {
        if (name == null || name.isBlank() || name.length() > 255 || type == null || discount == null || discount.signum() < 0
            || maxUseCount <= 0 || minOrderAmount == null || minOrderAmount.signum() < 0 || expiredAt == null || totalQuantity <= 0
            || startsAt == null || !startsAt.isBefore(expiredAt) || !isValidMaxDiscountAmount(type, maxDiscountAmount)) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        this.name = name;
        this.type = type;
        this.discount = discount;
        this.maxUseCount = maxUseCount;
        this.minOrderAmount = minOrderAmount;
        this.maxDiscountAmount = maxDiscountAmount;
        this.expiredAt = expiredAt;
        this.totalQuantity = totalQuantity;
        this.issuedQuantity = 0;
        this.startsAt = startsAt;
    }

    public boolean isIssuableAt(final LocalDateTime now) {
        return !now.isBefore(startsAt) && now.isBefore(expiredAt);
    }

    public void issue() {
        issuedQuantity++;
    }

    public boolean isSoldOut() {
        return issuedQuantity >= totalQuantity;
    }

    public BigDecimal discountAmount(final BigDecimal price) {
        return type.discountAmount(discount, price, maxDiscountAmount);
    }

    /** 최대 할인 금액은 정률 쿠폰에만 둘 수 있고, 0보다 큰 정수 원이어야 한다. */
    private static boolean isValidMaxDiscountAmount(final CouponType type, final BigDecimal maxDiscountAmount) {
        if (maxDiscountAmount == null) {
            return true;
        }
        return type == CouponType.PERCENT_RATE && maxDiscountAmount.signum() > 0 && maxDiscountAmount.stripTrailingZeros().scale() <= 0;
    }
}
