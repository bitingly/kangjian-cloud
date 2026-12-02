-- ============================================================
-- P1-3 签到排队号:按【门店 + 当天】独立编号,并给并发重号加兜底
--
-- 问题:
--   ① app_checkin 没有 store_id,CheckinService 只能查"全表当天签到数":
--      中心店第 1 个 A001、高新店第 1 个 A002 —— 两家店的号连在一起,前台按号叫号会乱;
--   ② queue_no 上没有任何唯一约束,两个请求同时 selectCount 都拿到 5,
--      都生成 A006,两行都能插进去 → 重号。
--
-- 修法:
--   ① 冗余 store_id / checkin_date 两列,按 (store_id, checkin_date) 计数,号码按天、按店重置;
--   ② 加唯一索引 uk_checkin_store_date_queue(store_id, checkin_date, queue_no):
--      应用层撞索引就 +1 重试(见 CheckinService),不用分布式锁、不引新组件;
--   ③ 历史数据的门店只存在预约表里,从 app_appointment 回填。
--
-- ★ 写成幂等:列 / 索引已存在时不报错(MySQL 的 ADD COLUMN 没有 IF NOT EXISTS)
-- ============================================================

-- 1) store_id
SET @has_store := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_checkin'
                      AND COLUMN_NAME = 'store_id');
SET @sql := IF(@has_store > 0, 'SELECT 1',
  'ALTER TABLE app_checkin ADD COLUMN store_id BIGINT UNSIGNED NULL COMMENT ''门店ID(排队号按门店独立编号)'' AFTER appointment_id');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) checkin_date
SET @has_date := (SELECT COUNT(*) FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_checkin'
                     AND COLUMN_NAME = 'checkin_date');
SET @sql := IF(@has_date > 0, 'SELECT 1',
  'ALTER TABLE app_checkin ADD COLUMN checkin_date DATE NULL COMMENT ''签到日期(排队号按天重置)'' AFTER store_id');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3) 回填历史数据:门店来自预约表,日期取签到时间的日期部分
UPDATE app_checkin c
  JOIN app_appointment a ON a.id = c.appointment_id
   SET c.store_id = a.store_id,
       c.checkin_date = DATE(c.checkin_time)
 WHERE c.store_id IS NULL OR c.checkin_date IS NULL;

-- 4) 唯一索引:同店同一天一个号只能用一次(并发重号的最终拦截)
SET @has_uk := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_checkin'
                   AND INDEX_NAME = 'uk_checkin_store_date_queue');
SET @sql := IF(@has_uk > 0, 'SELECT 1',
  'ALTER TABLE app_checkin ADD UNIQUE KEY uk_checkin_store_date_queue (store_id, checkin_date, queue_no)');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5) 按店按天统计排队号走唯一索引的最左前缀 (store_id, checkin_date),不用再加普通索引
