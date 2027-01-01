package com.book.core.notification.infrastructure.scheduler;

import com.book.core.notification.application.service.PriceAlertService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.price-alert.enabled", havingValue = "true", matchIfMissing = true)
public class PriceAlertScheduler {
    private final PriceAlertService alerts;

    /** 결제 복구·주문 만료 등이 쓰는 공용 스케줄러와 서로 기다리지 않도록 분리한다. */
    @Bean(defaultCandidate = false, destroyMethod = "shutdown")
    static ScheduledExecutorService priceAlertExecutor() {
        return Executors.newSingleThreadScheduledExecutor();
    }

    @Scheduled(cron = "0 * * * * *", scheduler = "priceAlertExecutor")
    @SchedulerLock(name = "couponPriceAlertDiscovery", lockAtMostFor = "PT5M")
    public void discover() {
        alerts.discover();
    }

    @Scheduled(fixedDelay = 1000, initialDelay = 1000, scheduler = "priceAlertExecutor")
    @SchedulerLock(name = "priceAlertDispatch", lockAtMostFor = "PT5M")
    public void dispatch() {
        alerts.dispatch();
    }
}
