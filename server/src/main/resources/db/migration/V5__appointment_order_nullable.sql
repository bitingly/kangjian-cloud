-- 预约可以【先于订单】创建(用户先锁号源,再付款),所以 order_id / order_item_id 必须可空。
ALTER TABLE app_appointment MODIFY COLUMN order_id BIGINT UNSIGNED NULL COMMENT '关联订单ID(可空,先锁号后付款)';
ALTER TABLE app_appointment MODIFY COLUMN order_item_id BIGINT UNSIGNED NULL COMMENT '关联订单明细ID(可空)';