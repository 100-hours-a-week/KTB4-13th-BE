package com.book.core.book.application.port;

import java.time.Duration;

public interface NewBookRetryWait {
    void await(Duration delay);
}
