package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AppWarmupConfigurationTest {
    private final ApplicationContextRunner contextRunner =
        new ApplicationContextRunner().withUserConfiguration(AppWarmupConfiguration.class);

    @Test
    void 설정이_비활성화면_웜업_빈을_등록하지_않는다() {
        contextRunner.run((final AssertableApplicationContext context) -> {
            assertThat(context).doesNotHaveBean(AppWarmupRunner.class);
            assertThat(context).doesNotHaveBean(AppWarmupHealthIndicator.class);
        });
    }

    @Test
    void 설정이_활성화되면_웜업_실행기와_헬스_지표를_등록한다() {
        contextRunner.withPropertyValues(
            "app.warmup.enabled=true",
            "app.warmup.total-requests=50",
            "app.warmup.concurrency=4",
            "app.warmup.max-duration=5s",
            "app.warmup.request-timeout=1s").run((final AssertableApplicationContext context) -> {
                assertThat(context).hasSingleBean(AppWarmupRunner.class);
                assertThat(context).hasSingleBean(AppWarmupHealthIndicator.class);
                final AppWarmupProperties properties = context.getBean(AppWarmupProperties.class);
                assertThat(properties.totalRequests()).isEqualTo(50);
                assertThat(properties.concurrency()).isEqualTo(4);
            });
    }
}
