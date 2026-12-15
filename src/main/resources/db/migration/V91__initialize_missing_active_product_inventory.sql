START TRANSACTION;

INSERT INTO product_stock_invalidations (product_id)
SELECT product.id
FROM products product
JOIN books book ON book.id = product.book_id
LEFT JOIN product_inventory inventory ON inventory.product_id = product.id
WHERE product.deleted_at IS NULL
  AND book.deleted_at IS NULL
  AND inventory.product_id IS NULL;

INSERT INTO product_inventory (product_id, on_hand_quantity, reserved_quantity)
SELECT product.id, 0, 0
FROM products product
JOIN books book ON book.id = product.book_id
LEFT JOIN product_inventory inventory ON inventory.product_id = product.id
WHERE product.deleted_at IS NULL
  AND book.deleted_at IS NULL
  AND inventory.product_id IS NULL
ON DUPLICATE KEY UPDATE product_id = product_inventory.product_id;

COMMIT;
