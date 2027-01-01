package com.book.core.product.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.book.core.product.application.port.ProductViewRepositoryPort;
import com.book.core.product.application.usecase.RecordProductViewUseCase;
import java.time.Clock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.EnableAsync;

class ProductViewAsyncConfigurationTest {
    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void 저장이_멈춰도_호출자는_기다리지_않고_대기열이_차면_기록을_버린다() throws InterruptedException {
        final ProductViewRepositoryPort views = mock(ProductViewRepositoryPort.class);
        final CountDownLatch started = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        doAnswer((final InvocationOnMock invocation) -> {
            started.countDown();
            release.await();
            return null;
        }).when(views).record(any(), any(), any());
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(ProductViewRepositoryPort.class, () -> views);
            context.registerBean(Clock.class, Clock::systemUTC);
            context.register(AsyncTestConfiguration.class, ProductViewAsyncConfiguration.class, RecordProductViewUseCase.class);
            context.refresh();
            final RecordProductViewUseCase recorder = context.getBean(RecordProductViewUseCase.class);
            try {
                for (int count = 0; count < 1002; count++) {
                    recorder.execute(42L, 20L);
                }
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> recorder.execute(42L, 20L)).isInstanceOf(TaskRejectedException.class);
            } finally {
                release.countDown();
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAsync
    static class AsyncTestConfiguration {
    }
}
