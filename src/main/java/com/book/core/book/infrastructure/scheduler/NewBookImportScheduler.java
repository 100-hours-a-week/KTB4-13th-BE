package com.book.core.book.infrastructure.scheduler;

import com.book.common.config.scheduler.SchedulerLockConfig;
import com.book.core.book.application.service.NewBookImportService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.core.LockAssert;
import net.javacrumbs.shedlock.spring.annotation.LockProviderToUse;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.new-book.enabled", havingValue = "true")
@RequiredArgsConstructor
class NewBookImportScheduler {
    static final String LOCK_NAME = "new-book-import";
    private final NewBookImportService imports;

    @Bean(defaultCandidate = false, destroyMethod = "shutdown")
    static ScheduledExecutorService newBookImportExecutor(
        @Value("${app.new-book.national-library-key}") final String nationalLibraryKey,
        @Value("${app.new-book.jeongbo-naru-key}") final String jeongboNaruKey
    ) {
        if (nationalLibraryKey.isBlank() || jeongboNaruKey.isBlank()) {
            throw new IllegalArgumentException("Both new book catalog API keys are required");
        }
        return Executors.newSingleThreadScheduledExecutor();
    }

    @Scheduled(cron = "${app.new-book.collection-cron:0 0/30 3-6 * * *}", zone = "Asia/Seoul", scheduler = "newBookImportExecutor")
    @LockProviderToUse(SchedulerLockConfig.KEEP_ALIVE_LOCK_PROVIDER)
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${app.new-book.lock-at-most-for:PT10M}",
        lockAtLeastFor = "${app.new-book.lock-at-least-for:PT1M}")
    public void importNewBooks() {
        LockAssert.assertLocked();
        imports.importNewBooks(LocalDate.now(ZoneId.of("Asia/Seoul")));
    }
}
