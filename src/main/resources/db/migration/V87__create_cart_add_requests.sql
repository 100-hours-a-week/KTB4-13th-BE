CREATE TABLE cart_add_requests (
    id BIGINT NOT NULL AUTO_INCREMENT,
    cart_id BIGINT NOT NULL,
    request_key VARCHAR(100) COLLATE utf8mb4_0900_bin NOT NULL,
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_cart_add_requests_cart_key UNIQUE (cart_id, request_key),
    CONSTRAINT fk_cart_add_requests_cart FOREIGN KEY (cart_id) REFERENCES carts (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
