package com.book.core.product.infrastructure.scheduler;

import com.book.core.product.application.usecase.InvalidateProductStockCacheUseCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProductStockInvalidationScheduler {
    private final InvalidateProductStockCacheUseCase invalidateStockCache;

    @Scheduled(fixedDelay = 1000, initialDelay = 1000)
    @SchedulerLock(name = "productStockInvalidation", lockAtMostFor = "PT1M")
    public void invalidate() {
        try {
            invalidateStockCache.execute();
        } catch (final RuntimeException exception) {
            log.warn("[PRODUCT] 표시 재고 캐시 무효화에 실패했습니다. 다음 실행에서 다시 시도합니다.", exception);
        }
    }
}
