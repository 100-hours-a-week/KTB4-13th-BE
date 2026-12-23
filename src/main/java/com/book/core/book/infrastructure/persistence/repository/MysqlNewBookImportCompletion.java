package com.book.core.book.infrastructure.persistence.repository;

import com.book.core.book.application.port.NewBookImportCompletion;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class MysqlNewBookImportCompletion implements NewBookImportCompletion {
    private final JdbcTemplate jdbc;

    @Override
    public boolean isCompleted(final LocalDate date) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM new_book_import_completion WHERE import_date = ?)", Boolean.class, date));
    }

    @Override
    public void complete(final LocalDate date) {
        jdbc.update("INSERT IGNORE INTO new_book_import_completion (import_date) VALUES (?)", date);
    }
}
