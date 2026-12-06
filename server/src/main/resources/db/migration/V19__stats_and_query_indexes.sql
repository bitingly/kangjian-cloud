-- ============================================================
-- P1-2 补齐统计/查询类 SQL 缺失的索引
--
-- 背景:管理端看板与预约链路有三类高频条件查询,当前都没索引可走:
--
--   ① app_appointment 按 order_id 查 —— V9 删掉 uk_appt_order_item 后,
--      order_id 上再无任何索引。以下三处全都是全表扫:
--        · AppointmentCreateService: 幂等快查 order_id + status IN (0,1,3)
--        · OrderCancelService:        order_id + status IN (0,3)
--        · OrderQueryService.detail:  order_id
--      约号表随订单线性增长,没索引时每次约号/取消都要扫全表。
--
--   ② app_checkin 按 checkin_date 单列查 —— 工作台每次刷新都发两条:
--        · COUNT(*) WHERE checkin_date = today            (今日签到)
--        · COUNT(*) WHERE checkin_date = today AND queue_status = 2  (检查中)
--      V13 的唯一索引是 (store_id, checkin_date, queue_no),V17 的普通索引是
--      (store_id, checkin_date, queue_status) —— 两者最左列都是 store_id,
--      不带门店的按天统计用不上,只能全表扫。
--
--   ③ (顺带)oms_order 的 create_time 已有 idx_order_create_time,
--      看板的按天/按月聚合可走它,无需新增。
--
-- ★ 写成幂等:索引已存在时不报错,可重复执行(Flyway 重跑 / 手工补执行都安全)
-- ============================================================

-- ① 预约表:order_id + status
--    status 放在第二列,配合上面的 status IN (...) 过滤;
--    只用 order_id 的查询也能走最左前缀,不必再单独建单列索引。
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_appointment'
                   AND INDEX_NAME = 'idx_appt_order_status');
SET @sql := IF(@exists = 0,
               'ALTER TABLE app_appointment ADD KEY idx_appt_order_status (order_id, status)',
               'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ② 签到表:checkin_date + queue_status
--    按天统计签到数(不带门店)和"检查中"人数都命中这条索引,且可覆盖 queue_status 过滤。
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_checkin'
                   AND INDEX_NAME = 'idx_checkin_date_status');
SET @sql := IF(@exists = 0,
               'ALTER TABLE app_checkin ADD KEY idx_checkin_date_status (checkin_date, queue_status)',
               'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
