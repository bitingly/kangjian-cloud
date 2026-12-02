-- 邮箱注册模式下,用户没有手机号,phone 必须可空。
-- (uk_customer_phone 仍是唯一索引;MySQL 唯一索引允许多个 NULL,不影响)
ALTER TABLE cus_customer MODIFY COLUMN phone VARCHAR(20) NULL COMMENT '手机号(邮箱注册时为空)';