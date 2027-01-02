package com.book.core.coupon.infrastructure.cache;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * 발급 정책 캐시 저장 알림 구독을 시작하고, 시작에 실패하면 다시 시도합니다.<br>
 * 구독하지 못한 동안 대기 요청은 기존 폴링 간격으로 Redis를 다시 조회합니다.
 */
@Slf4j
class CouponPolicyLoadListenerStarter {
    private static final long RETRY_INTERVAL_SECONDS = 5;

    private final RedisMessageListenerContainer listenerContainer;
    private final ScheduledExecutorService executor =
        Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("coupon-policy-load-listener").factory());

    CouponPolicyLoadListenerStarter(final RedisMessageListenerContainer listenerContainer) {
        this.listenerContainer = listenerContainer;
    }

    @EventListener(ApplicationReadyEvent.class)
    void retryUntilStarted() {
        executor.scheduleWithFixedDelay(this::startListener, 0, RETRY_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    void startListener() {
        if (listenerContainer.isRunning()) {
            return;
        }
        try {
            listenerContainer.start();
        } catch (final RuntimeException exception) {
            try {
                listenerContainer.stop();
            } catch (final RuntimeException stopException) {
                log.atWarn().addKeyValue("cause", stopException.getClass().getSimpleName())
                    .log("[COUPON] 발급 정책 캐시 알림 구독을 중지하지 못했습니다.");
            }
            log.atWarn().addKeyValue("retryIntervalSeconds", RETRY_INTERVAL_SECONDS)
                .addKeyValue("cause", exception.getClass().getSimpleName()).log("[COUPON] 발급 정책 캐시 알림 구독을 시작하지 못해 다시 시도합니다.");
        }
    }

    @PreDestroy
    void close() {
        executor.shutdownNow();
        if (listenerContainer.isRunning()) {
            listenerContainer.stop();
        }
    }
}
