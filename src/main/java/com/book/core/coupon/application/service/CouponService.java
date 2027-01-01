package com.book.core.coupon.application.service;

import com.book.core.coupon.application.command.CreateCouponCommand;
import com.book.core.coupon.application.command.GetCouponsCommand;
import com.book.core.coupon.application.command.IssueCouponCommand;
import com.book.core.coupon.application.result.CouponIssueState;
import com.book.core.coupon.application.result.CouponResult;
import com.book.core.coupon.application.usecase.CreateCouponUseCase;
import com.book.core.coupon.application.usecase.EnqueueCouponIssueUseCase;
import com.book.core.coupon.application.usecase.GetCouponIssuePolicyUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.GetCouponsUseCase;
import com.book.core.coupon.application.usecase.InvalidateProductCouponTargetsUseCase;
import com.book.core.coupon.application.usecase.IssueCouponUseCase;
import java.util.List;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class CouponService {
    private final GetCouponTargetsUseCase couponTargetReader;
    private final GetCouponsUseCase couponReader;
    private final CreateCouponUseCase couponCreator;
    private final InvalidateProductCouponTargetsUseCase couponTargetInvalidator;
    private final IssueCouponUseCase issueCouponUseCase;
    private final GetCouponIssuePolicyUseCase getCouponIssuePolicyUseCase;

    private final EnqueueCouponIssueUseCase enqueueCouponIssueUseCase;

    public CouponResult createCoupon(final CreateCouponCommand command) {
        final CouponResult coupon = couponCreator.execute(command);
        // 쿠폰은 이미 커밋됐다. 실패로 응답하면 관리자가 같은 쿠폰을 다시 등록하므로 캐시 만료에 맡긴다.
        try {
            couponTargetInvalidator.execute(command.productIds(), command.categoryIds());
        } catch (final RuntimeException exception) {
            log.warn("[COUPON] 쿠폰 등록 후 대상 캐시를 무효화하지 못했습니다. couponId={}, cause={}", coupon.id(),
                exception.getClass().getSimpleName());
        }
        return coupon;
    }

    public void issue(final IssueCouponCommand command) {
        issueCouponUseCase.rejectIfSoldOut(command.couponId());
        final CouponIssueState issueState = getCouponIssuePolicyUseCase.execute(command.couponId());
        enqueueCouponIssueUseCase.execute(command, issueState);
    }

    public List<CouponResult> getCoupons(final GetCouponsCommand command) {
        return couponReader.execute(command.couponIds());
    }

    public List<CouponResult> getCouponsForProducts(final List<Long> productIds) {
        final var couponIds = couponTargetReader.execute(productIds);
        return couponReader.execute(couponIds);
    }
}
