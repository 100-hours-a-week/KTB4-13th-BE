ALTER TABLE coupon_target
    ADD INDEX idx_coupon_target_type_id_deleted (target_type, target_id, deleted_at);
