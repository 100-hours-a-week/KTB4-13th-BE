package com.book.core.product.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
class ProductViewAsyncConfiguration {
    /** DB가 느려도 상품 상세 응답과 다른 비동기 작업이 밀리지 않도록 분리한다. 대기열이 차면 기록을 버린다. */
    @Bean(defaultCandidate = false)
    ThreadPoolTaskExecutor productViewExecutor() {
        final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("product-view-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(1000);
        return executor;
    }
}
