ALTER TABLE mkt_coupon_user
    ADD INDEX idx_coupon_user_order_status (order_id, status);
