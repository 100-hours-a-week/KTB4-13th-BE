package com.book.core.book.application.port;

import java.time.LocalDate;

public interface NewBookImportCompletion {
    boolean isCompleted(LocalDate date);

    void complete(LocalDate date);
}
