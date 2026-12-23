CREATE TABLE new_book_import_completion (
    import_date DATE NOT NULL PRIMARY KEY,
    completed_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
