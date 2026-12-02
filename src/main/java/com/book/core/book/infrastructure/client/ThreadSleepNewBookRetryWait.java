package com.book.core.book.infrastructure.client;

import com.book.core.book.application.port.NewBookRetryWait;
import java.time.Duration;
import org.springframework.stereotype.Component;

@Component
class ThreadSleepNewBookRetryWait implements NewBookRetryWait {
    @Override
    public void await(final Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("New book retry wait was interrupted", exception);
        }
    }
}
