package com.book.core.notification.application.service;

import com.book.common.exception.CoreException;
import com.book.common.exception.ErrorCode;
import com.book.core.coupon.application.result.CouponPriceDrop;
import com.book.core.coupon.application.usecase.GetBestCouponUseCase;
import com.book.core.coupon.application.usecase.GetCouponTargetsUseCase;
import com.book.core.notification.application.command.CreateNotificationCommand;
import com.book.core.notification.application.result.PriceAlertJob;
import com.book.core.notification.application.usecase.CreateNotificationUseCase;
import com.book.core.notification.application.usecase.PriceAlertJobUseCase;
import com.book.core.product.application.command.GetProductDetailCommand;
import com.book.core.product.application.result.GetProductDetailResult;
import com.book.core.product.application.usecase.GetProductDetailUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PriceAlertService {
    // 스케줄러 스레드를 오래 점유하지 않도록 조회와 발송을 각각 이 시간 안에 멈춘다.
    private static final Duration RUN_LIMIT = Duration.ofSeconds(10);
    private static final DateTimeFormatter EXPIRY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final PriceAlertJobUseCase jobs;
    private final GetProductDetailUseCase products;
    private final GetCouponTargetsUseCase targets;
    private final GetBestCouponUseCase prices;
    private final CreateNotificationUseCase notifications;
    private final MeterRegistry metrics;
    private final Clock clock;

    public void discover() {
        final LocalDateTime now = LocalDateTime.now(clock);
        final long deadline = System.nanoTime() + RUN_LIMIT.toNanos();
        boolean found = true;
        while (found && System.nanoTime() < deadline) {
            found = jobs.discoverPage(now);
        }
    }

    public void dispatch() {
        final long deadline = System.nanoTime() + RUN_LIMIT.toNanos();
        List<PriceAlertJob> batch = jobs.due(LocalDateTime.now(clock));
        while (!batch.isEmpty()) {
            dispatch(batch);
            if (System.nanoTime() >= deadline) {
                return;
            }
            batch = jobs.due(LocalDateTime.now(clock));
        }
    }

    private void dispatch(final List<PriceAlertJob> batch) {
        final Map<ProductStart, ProductCoupons> coupons = new HashMap<>();
        for (final PriceAlertJob job : batch) {
            try {
                final Optional<CreateNotificationCommand> message = evaluate(job, coupons);
                if (notifications.finishPriceAlert(job, message)) {
                    metrics.counter("price.alert.saved").increment();
                    metrics.timer("price.alert.delay").record(Duration.between(job.startsAt(), LocalDateTime.now(clock)));
                }
            } catch (final RuntimeException exception) {
                log.warn("[PRICE_ALERT] 가격 알림 처리 실패. jobId={}, failures={}", job.id(), job.failures(), exception);
                if (jobs.fail(job, LocalDateTime.now(clock))) {
                    metrics.counter("price.alert.failure", "result", failureType(job)).increment();
                }
            }
        }
    }

    private String failureType(final PriceAlertJob job) {
        if (job.failures() >= 3) {
            return "failed";
        }
        return "retry";
    }

    private Optional<CreateNotificationCommand> evaluate(
        final PriceAlertJob job,
        final Map<ProductStart, ProductCoupons> coupons
    ) {
        final GetProductDetailResult product;
        try {
            product = products.execute(new GetProductDetailCommand(job.productId()));
        } catch (final CoreException exception) {
            if (exception.errorCode() == ErrorCode.PRODUCT_NOT_FOUND) {
                return Optional.empty();
            }
            throw exception;
        }
        if (product.stockQuantity() <= 0) {
            return Optional.empty();
        }
        final ProductCoupons productCoupons =
            coupons.computeIfAbsent(new ProductStart(job.productId(), job.startsAt()), this::loadCoupons);
        final Set<Long> current = productCoupons.current();
        final Set<Long> starting = productCoupons.starting();
        if (starting.isEmpty()) {
            return Optional.empty();
        }
        final Set<Long> previous = new HashSet<>(current);
        previous.removeAll(starting);
        return prices
            .compare(job.userId(), product.discountedPrice(), previous, product.discountedPrice(), current, LocalDateTime.now(clock))
            .filter((final CouponPriceDrop drop) -> !drop.coupon().owned() && starting.contains(drop.coupon().couponId()))
            .map((final CouponPriceDrop drop) -> message(job.userId(), product.itemName(), drop));
    }

    private ProductCoupons loadCoupons(final ProductStart key) {
        final Set<Long> current = targets.execute(List.of(key.productId()));
        if (current.isEmpty()) {
            return new ProductCoupons(current, Set.of());
        }
        return new ProductCoupons(current, jobs.startingCoupons(key.startsAt(), current));
    }

    private CreateNotificationCommand message(final Long userId, final String name, final CouponPriceDrop drop) {
        final String body = "‘%s’ 예상 구매가가 %s원에서 %s원으로 내렸어요. ‘%s’ 쿠폰을 받아 사용하세요. 만료 시각은 %s입니다."
            .formatted(name, drop.before().stripTrailingZeros().toPlainString(), drop.after().stripTrailingZeros().toPlainString(),
                drop.coupon().couponName(), drop.expiredAt().format(EXPIRY));
        return new CreateNotificationCommand(userId, "관심 상품 쿠폰 적용가 하락", body);
    }

    private record ProductStart(long productId, LocalDateTime startsAt) {
    }

    private record ProductCoupons(Set<Long> current, Set<Long> starting) {
    }
}
