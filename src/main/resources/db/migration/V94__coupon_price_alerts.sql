CREATE TABLE product_views (
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    viewed_on DATE NOT NULL,
    first_viewed_at DATETIME(6) NOT NULL,
    last_viewed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, product_id, viewed_on),
    INDEX idx_views_product_time (product_id, last_viewed_at, first_viewed_at, user_id)
) ENGINE=InnoDB;

CREATE INDEX idx_target_coupon_active ON coupon_target (coupon_id, deleted_at, target_type, target_id);
CREATE INDEX idx_library_book_active_user ON user_library_books (book_id, deleted_at, user_id);
CREATE INDEX idx_cart_interest ON cart_item (product_id, deleted_at, cart_id);

CREATE TABLE coupon_alert_scan (
    coupon_id BIGINT NOT NULL PRIMARY KEY,
    starts_at DATETIME(6) NOT NULL,
    product_cursor BIGINT NOT NULL DEFAULT 0,
    user_cursor BIGINT NOT NULL DEFAULT 0,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    INDEX idx_alert_scan_due (completed, starts_at, coupon_id)
) ENGINE=InnoDB;

-- 이미 시작한 쿠폰은 소급 발송하지 않는다.
INSERT INTO coupon_alert_scan (coupon_id, starts_at)
SELECT id, starts_at FROM coupon WHERE deleted_at IS NULL AND starts_at > (UTC_TIMESTAMP(6) + INTERVAL 9 HOUR);

CREATE TABLE price_alert_jobs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    starts_at DATETIME(6) NOT NULL,
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    failures INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_price_alert (starts_at, user_id, product_id),
    INDEX idx_alert_due (state, next_attempt_at, id)
) ENGINE=InnoDB;
