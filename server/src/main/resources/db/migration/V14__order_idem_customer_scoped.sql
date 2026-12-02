-- ============================================================
-- P1-1 下单幂等键改成【按用户隔离】的唯一索引
--
-- 原来的 uk_order_idem 只有 (idempotent_key) 一列 —— 全表唯一:
--   ① 用户 B 传一个和用户 A 相同的 key 时,OrderCreateService 的幂等快查
--      (以前没带 customer_id)会把 A 的订单当成 B 的订单返回:
--      拿到别人的订单号、金额、状态;
--   ② 就算查询修好了,插入时用户 B 仍然会撞全表唯一索引 → 500。
--
-- 索引改成 (customer_id, idempotent_key):
--   · 同一个用户用同一个 key 重复提交 → 命中索引,只会落一笔订单(幂等仍然成立)
--   · 不同用户用同一个 key → customer_id 不同,互不影响
--
-- ★ 应用层同步改:OrderCreateService 的幂等快查加了 .eq(customer_id, ...)
-- ★ 写成幂等:索引不存在/存在都不报错,可重复执行
-- ============================================================

-- ① 删掉旧的【全表唯一】索引
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'oms_order'
                   AND INDEX_NAME = 'uk_order_idem');
SET @sql := IF(@exists > 0, 'DROP INDEX uk_order_idem ON oms_order', 'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ② 加新的复合唯一索引
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'oms_order'
                   AND INDEX_NAME = 'uk_order_customer_idem');
SET @sql := IF(@exists = 0,
               'ALTER TABLE oms_order ADD UNIQUE KEY uk_order_customer_idem (customer_id, idempotent_key)',
               'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 说明:idempotent_key 可空,MySQL 的唯一索引允许多行 NULL,
--       所以历史订单(幂等键为 NULL)不会互相冲突。
