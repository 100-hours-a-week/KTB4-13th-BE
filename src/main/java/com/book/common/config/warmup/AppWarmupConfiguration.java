package com.book.common.config.warmup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * {@code app.warmup.enabled=true}일 때 기동 웜업 실행기를 활성화합니다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AppWarmupProperties.class)
@ConditionalOnProperty(prefix = "app.warmup", name = "enabled", havingValue = "true")
@Import(AppWarmupRunner.class)
public class AppWarmupConfiguration {
}
