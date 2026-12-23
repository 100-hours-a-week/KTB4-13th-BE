package com.book.common.config.scheduler;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutorListener;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import net.javacrumbs.shedlock.support.KeepAliveLockProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class SchedulerLockConfig {
    public static final String KEEP_ALIVE_LOCK_PROVIDER = "keepAliveLockProvider";

    @Bean
    @Primary
    JdbcTemplateLockProvider lockProvider(final JdbcTemplate jdbc) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder().withJdbcTemplate(jdbc).usingDbTime().build());
    }

    @Bean(defaultCandidate = false, destroyMethod = "shutdownNow")
    ScheduledExecutorService lockKeepAliveExecutor() {
        return Executors.newSingleThreadScheduledExecutor();
    }

    /** 실행 중인 동안 lockAtMostFor의 절반마다 락을 연장합니다. 실행 시간이 긴 작업에만 @LockProviderToUse로 지정합니다. */
    @Bean(KEEP_ALIVE_LOCK_PROVIDER)
    LockProvider keepAliveLockProvider(
        final JdbcTemplateLockProvider lockProvider,
        final MeterRegistry registry,
        @Qualifier("lockKeepAliveExecutor") final ScheduledExecutorService executor
    ) {
        return new KeepAliveLockProvider(new ExtendFailureCountingLockProvider(lockProvider, registry), executor);
    }

    @Bean
    LockingTaskExecutorListener schedulerLockListener(final MeterRegistry registry) {
        return new SchedulerLockListener(registry);
    }
}
