package com.book.common.config.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import net.javacrumbs.shedlock.core.ExtensibleLockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;

class ExtendFailureCountingLockProviderTest {
    private static final Duration AT_MOST = Duration.ofSeconds(30);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ExtensibleLockProvider delegate = mock(ExtensibleLockProvider.class);
    private final SimpleLock lock = mock(SimpleLock.class);

    @Test
    void 연장이_거절되거나_예외가_나면_실패로_세고_성공은_세지_않는다() {
        final LockConfiguration configuration = new LockConfiguration(Instant.now(), "test", AT_MOST, Duration.ZERO);
        when(delegate.lock(configuration)).thenReturn(Optional.of(lock));
        when(lock.extend(AT_MOST, Duration.ZERO)).thenReturn(Optional.of(lock)).thenReturn(Optional.empty())
            .thenThrow(new IllegalStateException());
        final SimpleLock counted = new ExtendFailureCountingLockProvider(delegate, registry).lock(configuration).orElseThrow();

        final SimpleLock extended = counted.extend(AT_MOST, Duration.ZERO).orElseThrow();
        assertThat(failures()).isZero();

        assertThat(extended.extend(AT_MOST, Duration.ZERO)).isEmpty();
        assertThatThrownBy(() -> extended.extend(AT_MOST, Duration.ZERO)).isInstanceOf(IllegalStateException.class);
        assertThat(failures()).isEqualTo(2);
    }

    private double failures() {
        return SchedulerLockListener.extendFailures(registry, "test").count();
    }
}
