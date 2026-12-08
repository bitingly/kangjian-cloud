-- ============================================================================
-- V31  一条订单明细只能有一张【有效】预约
--
-- 背景(P0-2):
--   V9 删掉了 uk_appt_order_item,理由是"取消预约后同一明细要能重新预约"。
--   删掉之后应用层靠「订单 status 1→2 的条件更新」保证一单一约 —— 但那个 CAS 的
--   粒度是【订单】,不是【明细】。一单多套餐(购物车允许加多个套餐)时:
--     · AppointmentCreateService 只取明细第一条(limit 1);
--     · 第一条约成功后订单已是 2,第二条明细再来约号直接被状态机挡掉;
--     · 第二条明细的钱已经付了,永远约不上号,也无法单独退款(取消订单会连带
--       把唯一那张预约也退掉)。
--   真实数据:订单 9008 有明细 9008(套餐A)+ 9009(套餐B),只有 9008 约上了。
--
-- 为什么用【生成列 + 唯一索引】而不是直接给 order_item_id 加唯一索引:
--   直接加唯一索引会让"取消后重新预约"撞索引(这正是 V9 删它的原因)。
--   唯一索引允许多个 NULL,所以把"有效"折算成 NULL:
--     有效(status 0待体检/1已完成/3已改约 且未逻辑删除) → 生成列 = order_item_id
--     无效(status 2已取消 或已逻辑删除)               → 生成列 = NULL
--   同一明细最多一张有效预约,取消后可以再约 —— 两个需求同时满足,且由数据库保证,
--   不依赖应用层记得写对。
--
-- 为什么 status=1(已完成)也算有效:体检做完了,这条明细的履约已经发生,
--   不应该还能再约一次。
--
-- 幂等:列/索引已存在时不报错。
-- ============================================================================

-- ① 生成列:有效预约的明细 id,无效的为 NULL
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_appointment'
                       AND COLUMN_NAME = 'active_order_item_id');
SET @sql := IF(@col_exists > 0, 'SELECT 1',
    'ALTER TABLE app_appointment
       ADD COLUMN active_order_item_id BIGINT UNSIGNED
         GENERATED ALWAYS AS (
           IF(`deleted` = 0 AND `status` IN (0, 1, 3) AND `order_item_id` IS NOT NULL,
              `order_item_id`, NULL)
         ) VIRTUAL
       COMMENT ''有效预约的明细id(生成列,仅为唯一索引服务,勿手工写入)''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ② 唯一索引
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_appointment'
                       AND INDEX_NAME = 'uk_appt_active_order_item');
SET @sql := IF(@idx_exists > 0, 'SELECT 1',
    'ALTER TABLE app_appointment
       ADD UNIQUE KEY uk_appt_active_order_item (active_order_item_id)');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
