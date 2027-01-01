package com.book.core.coupon.application.usecase;

import com.book.common.annotation.UseCase;
import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.application.command.CreateCouponCommand;
import com.book.core.coupon.application.port.CouponRepositoryPort;
import com.book.core.coupon.application.port.CouponStockPort;
import com.book.core.coupon.application.port.CouponTargetRepositoryPort;
import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.domain.Coupon;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@UseCase
@RequiredArgsConstructor
public class CreateCouponUseCase {
    private final CouponRepositoryPort couponRepository;
    private final CouponStockPort couponStockPort;
    private final CouponTargetRepositoryPort targets;

    @Transactional
    public CouponResult execute(final CreateCouponCommand command) {
        if (!targets.areActive(command.productIds(), command.categoryIds())) {
            throw new CoreException(ErrorCode.INVALID_REQUEST);
        }
        final Coupon coupon = new Coupon(command.name(), command.type(), command.discount(), command.maxUseCount(),
            command.minOrderAmount(), command.maxDiscountAmount(), command.expiredAt(), command.totalQuantity(), command.startsAt());
        final Coupon savedCoupon = couponRepository.save(coupon);

        targets.register(savedCoupon.id(), savedCoupon.startsAt(), command.productIds(), command.categoryIds());
        couponStockPort.initialize(savedCoupon.id(), savedCoupon.totalQuantity());

        return CouponResult.from(savedCoupon);
    }
}
