package com.book.core.notification.infrastructure.scheduler;

import com.book.core.notification.application.service.PriceAlertService;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.price-alert.enabled", havingValue = "true", matchIfMissing = true)
public class PriceAlertScheduler {
    private final PriceAlertService alerts;

    @Scheduled(cron = "0 * * * * *")
    @SchedulerLock(name = "couponPriceAlertDiscovery", lockAtMostFor = "PT5M")
    public void discover() {
        alerts.discover();
    }

    @Scheduled(fixedDelay = 1000, initialDelay = 1000)
    @SchedulerLock(name = "priceAlertDispatch", lockAtMostFor = "PT5M")
    public void dispatch() {
        alerts.dispatch();
    }
}
