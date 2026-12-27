package com.book.common.config.warmup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * {@code app.warmup.enabled=true}일 때 기동 웜업 실행기와 헬스 게이트를 활성화합니다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AppWarmupProperties.class)
@ConditionalOnProperty(prefix = "app.warmup", name = "enabled", havingValue = "true")
public class AppWarmupConfiguration {
    @Bean
    public AppWarmupHealthIndicator appWarmupHealthIndicator() {
        return new AppWarmupHealthIndicator();
    }

    @Bean
    public AppWarmupRunner appWarmupRunner(
        final AppWarmupProperties properties,
        final AppWarmupHealthIndicator healthIndicator
    ) {
        return new AppWarmupRunner(properties, healthIndicator);
    }
}
