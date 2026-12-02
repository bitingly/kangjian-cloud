-- 业务规则变了:取消预约后订单保留,用户可以用同一条订单明细【重新预约】。
-- 原来的 uk_appt_order_item(order_item_id 唯一)会让第二次预约撞唯一索引,所以去掉它。
-- 改由应用层保证:① 约号按 order_id 查"还有效的预约"做幂等;② 同一体检人同一天同一门店不能重复预约。
-- ★ 写成幂等:索引不存在时不报错
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_appointment'
                   AND INDEX_NAME = 'uk_appt_order_item');
SET @sql := IF(@exists > 0, 'DROP INDEX uk_appt_order_item ON app_appointment', 'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;