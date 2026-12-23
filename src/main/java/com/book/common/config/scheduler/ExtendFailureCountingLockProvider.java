package com.book.common.config.scheduler;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.core.ExtensibleLockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.SimpleLock;

/** 락 연장 실패를 지표로 남깁니다. 실패 로그는 KeepAliveLockProvider가 남깁니다. */
@RequiredArgsConstructor
class ExtendFailureCountingLockProvider implements ExtensibleLockProvider {
    private final ExtensibleLockProvider delegate;
    private final MeterRegistry registry;

    @Override
    public Optional<SimpleLock> lock(final LockConfiguration configuration) {
        return delegate.lock(configuration).map((final SimpleLock lock) -> new CountingLock(lock, configuration.getName()));
    }

    @RequiredArgsConstructor
    private final class CountingLock implements SimpleLock {
        private final SimpleLock lock;
        private final String lockName;

        @Override
        public void unlock() {
            lock.unlock();
        }

        @Override
        public Optional<SimpleLock> extend(final Duration lockAtMostFor, final Duration lockAtLeastFor) {
            boolean extended = false;
            try {
                final Optional<SimpleLock> next = lock.extend(lockAtMostFor, lockAtLeastFor);
                extended = next.isPresent();
                return next.map((final SimpleLock extendedLock) -> new CountingLock(extendedLock, lockName));
            } finally {
                if (!extended) {
                    SchedulerLockListener.extendFailures(registry, lockName).increment();
                }
            }
        }
    }
}
