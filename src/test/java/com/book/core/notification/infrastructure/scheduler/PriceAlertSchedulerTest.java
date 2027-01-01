package com.book.core.notification.infrastructure.scheduler;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.book.core.notification.application.service.PriceAlertService;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

class PriceAlertSchedulerTest {
    @Test
    void 공용_스케줄러가_막혀도_알림을_발송한다() {
        final PriceAlertService alerts = mock(PriceAlertService.class);
        final CountDownLatch release = new CountDownLatch(1);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(PriceAlertService.class, () -> alerts);
            context.registerBean(BlockingTask.class, () -> new BlockingTask(release));
            context.register(SchedulingTestConfiguration.class, PriceAlertScheduler.class, TaskSchedulingAutoConfiguration.class);
            context.refresh();
            try {
                verify(alerts, timeout(5000)).dispatch();
            } finally {
                release.countDown();
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class SchedulingTestConfiguration {
    }

    static class BlockingTask {
        private final CountDownLatch release;

        BlockingTask(final CountDownLatch release) {
            this.release = release;
        }

        @Scheduled(fixedDelay = 60000)
        void block() throws InterruptedException {
            release.await();
        }
    }
}
