package com.book.common.config.warmup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AppWarmupConfigurationTest {
    private final ApplicationContextRunner contextRunner =
        new ApplicationContextRunner().withUserConfiguration(AppWarmupConfiguration.class);

    @Test
    void 설정이_비활성화면_웜업_실행기를_등록하지_않는다() {
        contextRunner.run((final AssertableApplicationContext context) -> assertThat(context).doesNotHaveBean(AppWarmupRunner.class));
    }

    @Test
    void 설정이_활성화되면_기본값으로_웜업_실행기를_등록한다() {
        contextRunner.withPropertyValues("app.warmup.enabled=true").run((final AssertableApplicationContext context) -> {
            assertThat(context).hasSingleBean(AppWarmupRunner.class);
            final AppWarmupProperties properties = context.getBean(AppWarmupProperties.class);
            assertThat(properties.totalRequests()).isEqualTo(2000);
            assertThat(properties.concurrency()).isEqualTo(10);
            assertThat(properties.maxDuration()).isEqualTo(Duration.ofSeconds(15));
            assertThat(properties.requestTimeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.paths()).contains("/api/v1/categories", "/api/v1/coupons?ids=1");
        });
    }

    @Test
    void 사용자_설정을_바인딩하고_0_이하_값은_거부한다() {
        contextRunner.withPropertyValues(
            "app.warmup.enabled=true",
            "app.warmup.total-requests=50",
            "app.warmup.concurrency=4").run((final AssertableApplicationContext context) -> {
                final AppWarmupProperties properties = context.getBean(AppWarmupProperties.class);
                assertThat(properties.totalRequests()).isEqualTo(50);
                assertThat(properties.concurrency()).isEqualTo(4);
            });

        contextRunner.withPropertyValues(
            "app.warmup.enabled=true",
            "app.warmup.total-requests=0").run((final AssertableApplicationContext context) -> assertThat(context).hasFailed());
    }
}
