CREATE TABLE product_views (
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    viewed_on DATE NOT NULL,
    first_viewed_at DATETIME(6) NOT NULL,
    last_viewed_at DATETIME(6) NOT NULL,
    view_count INT NOT NULL,
    PRIMARY KEY (user_id, product_id, viewed_on),
    INDEX idx_views_product_time (product_id, last_viewed_at, first_viewed_at, user_id)
) ENGINE=InnoDB;
