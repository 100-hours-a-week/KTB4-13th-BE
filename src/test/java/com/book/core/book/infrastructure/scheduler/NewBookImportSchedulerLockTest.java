package com.book.core.book.infrastructure.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.book.common.config.scheduler.SchedulerLockConfig;
import com.book.core.book.application.service.NewBookImportService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import net.javacrumbs.shedlock.core.LockAssert;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class NewBookImportSchedulerLockTest {
    private final NewBookImportService imports = mock(NewBookImportService.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1"));
    private final List<AnnotationConfigApplicationContext> contexts = new ArrayList<>();

    @BeforeEach
    void createLockTable() {
        jdbc.execute("""
            CREATE TABLE shedlock (name VARCHAR(64) NOT NULL PRIMARY KEY, lock_until TIMESTAMP(3) NOT NULL,
                locked_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), locked_by VARCHAR(255) NOT NULL)
            """);
    }

    @AfterEach
    void closeContexts() {
        contexts.forEach(AnnotationConfigApplicationContext::close);
    }

    @Test
    void 다른_인스턴스가_실행_중이면_배치를_건너뛰고_건너뜀을_기록한다() throws Exception {
        final var scheduler = start("PT0S");
        final var started = new CountDownLatch(1);
        final var release = new CountDownLatch(1);
        doAnswer((final var invocation) -> {
            started.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(imports).importNewBooks(any());

        try (var executor = Executors.newFixedThreadPool(2)) {
            final var first = executor.submit(scheduler::importNewBooks);
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            executor.submit(scheduler::importNewBooks).get(5, TimeUnit.SECONDS);
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
        }

        verify(imports, times(1)).importNewBooks(any());
        assertThat(attempts("acquired")).isEqualTo(1);
        assertThat(attempts("not_acquired")).isEqualTo(1);
    }

    @Test
    void 최소_점유_시간_안에는_끝난_뒤에도_다시_실행하지_않는다() throws Exception {
        final var scheduler = start("PT1M");

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(scheduler::importNewBooks).get(5, TimeUnit.SECONDS);
        }
        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(scheduler::importNewBooks).get(5, TimeUnit.SECONDS);
        }

        verify(imports, times(1)).importNewBooks(any());
        assertThat(attempts("not_acquired")).isEqualTo(1);
    }

    @Test
    void 실행_중에는_락을_연장하고_서버가_종료돼_연장이_멈추면_다음_시도에서_다른_서버가_이어받는다() throws Exception {
        final NewBookImportService otherImports = mock(NewBookImportService.class);
        final ScheduledExecutorService keepAliveExecutor = mock(ScheduledExecutorService.class);
        final ArgumentCaptor<Runnable> extension = ArgumentCaptor.forClass(Runnable.class);
        doReturn(mock(ScheduledFuture.class)).when(keepAliveExecutor).schedule(extension.capture(), anyLong(), any());
        final NewBookImportScheduler server = start("PT0S", imports, keepAliveExecutor);
        final NewBookImportScheduler otherServer = start("PT0S", otherImports, Executors.newSingleThreadScheduledExecutor());
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        doAnswer((final InvocationOnMock invocation) -> {
            started.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(imports).importNewBooks(any());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<?> running = executor.submit(server::importNewBooks);
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

                // 연장이 없으면 12분이 지나 락(10분)이 만료됩니다.
                elapseLockMinutes(6);
                extension.getValue().run();
                elapseLockMinutes(6);
                executor.submit(otherServer::importNewBooks).get(5, TimeUnit.SECONDS);
                verify(otherImports, never()).importNewBooks(any());

                // 서버가 종료되면 연장도 해제도 없습니다. 다음 시도는 30분 뒤입니다.
                elapseLockMinutes(30);
                executor.submit(otherServer::importNewBooks).get(5, TimeUnit.SECONDS);
                verify(otherImports, times(1)).importNewBooks(any());
            } finally {
                release.countDown();
            }
            running.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void 락_제공자를_지정하지_않은_스케줄러는_기본_락으로_실행된다() {
        start("PT0S");

        assertThat(contexts.getFirst().getBean(DefaultLockTask.class).run()).isTrue();

        assertThat(registry.get("scheduler.lock.attempts").tag("lock_name", "default-lock").tag("result", "acquired").counter().count())
            .isEqualTo(1);
    }

    static class DefaultLockTask {
        // 연장 락의 최솟값(30초)보다 짧으므로 기본 락 제공자를 쓸 때만 실행됩니다.
        @SchedulerLock(name = "default-lock", lockAtMostFor = "PT5S")
        public Boolean run() {
            LockAssert.assertLocked();
            return true;
        }
    }

    private NewBookImportScheduler start(final String lockAtLeastFor) {
        return start(lockAtLeastFor, imports, Executors.newSingleThreadScheduledExecutor());
    }

    private NewBookImportScheduler start(
        final String lockAtLeastFor,
        final NewBookImportService service,
        final ScheduledExecutorService keepAliveExecutor
    ) {
        final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        contexts.add(context);
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
            "app.new-book.enabled", "true",
            "app.new-book.national-library-key", "test",
            "app.new-book.jeongbo-naru-key", "test",
            "app.new-book.lock-at-least-for", lockAtLeastFor)));
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(MeterRegistry.class, () -> registry);
        context.registerBean(NewBookImportService.class, () -> service);
        context.registerBean("lockKeepAliveExecutor", ScheduledExecutorService.class, () -> keepAliveExecutor);
        context.register(SchedulerLockConfig.class, NewBookImportScheduler.class, DefaultLockTask.class);
        context.refresh();
        return context.getBean(NewBookImportScheduler.class);
    }

    /** 락 만료 시각을 당겨 시간이 지난 상태를 만듭니다. 연장 락의 최솟값이 30초라 실제 만료를 기다리지 않습니다. */
    private void elapseLockMinutes(final int minutes) {
        assertThat(jdbc.update("UPDATE shedlock SET lock_until = DATEADD(MINUTE, ?, lock_until) WHERE name = ?", -minutes,
            NewBookImportScheduler.LOCK_NAME)).isEqualTo(1);
    }

    private double attempts(final String result) {
        return registry.get("scheduler.lock.attempts").tag("lock_name", "new-book-import").tag("result", result).counter().count();
    }
}
