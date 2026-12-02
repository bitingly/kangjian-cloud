-- ============================================================================
-- V16 · MIS 管理端第 1 批:补齐前端契约字段 + 重建被 V10 删掉的两张营销表
--
-- 背景(三个问题):
--   ① web-mis 的「分类管理」要展示/编辑【分类编码 code】,「门店管理」要【日容量 capacity】,
--      而 V1 的 pms_category / pms_store 都没有这两列 → 补列 + 回填,否则两页一查就
--      Unknown column 'code' / 'capacity'。
--   ② V10__drop_unused_tables.sql 把 mkt_activity / mkt_rule 删了(当时代码里确实没人用),
--      但 MIS 的「活动管理」「定价规则」两页要靠它们 → 这里按 V1 的原始 DDL 重建。
--   ③ mkt_coupon 原本没有 deleted 列(券模板只增不删),而 MIS 的删除统一要求【逻辑删除】
--      (物理删会把 C 端"已领券"关联弄断)→ 补 deleted 列。
--
-- ★ 全部写成幂等:MySQL 8 不支持 ALTER TABLE ... ADD COLUMN IF NOT EXISTS,
--   所以先查 information_schema 再 PREPARE 动态执行,已存在就 'SELECT 1' 跳过。
--   写法对齐 V9 / V12 / V13 三份迁移。
-- ★ 重建的两张表和 V1 的差异只有两处,都是前端契约逼出来的:
--     mkt_activity.type   TINYINT → VARCHAR(20):前端 type 传的是中文
--                          「限时折扣 / 套餐立减 / 满减活动」,tinyint 的 1满减/2折扣/3时段特惠
--                          映射不上一一对应(两个中文会撞同一个 code),用 VARCHAR 存中文才无损往返;
--     mkt_activity.scope  VARCHAR(140):前端有「适用范围」列,原表只有 store_ids JSON 没 scope;
--     mkt_activity.deleted TINYINT:与原表不同,新增 —— 为了满足"MIS 删除必须是逻辑删除"。
--   其余列名 / 类型 / 索引与 V1 完全一致,mkt_rule 与 V1 一致(它本来就有 deleted)。
-- ============================================================================


-- ----------------------------------------------------------------------------
-- 1) pms_category.code —— 分类编码(前端 prop: code)
-- ----------------------------------------------------------------------------
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
                  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pms_category'
                    AND COLUMN_NAME = 'code');
SET @sql := IF(@has_col = 0,
    'ALTER TABLE pms_category ADD COLUMN code VARCHAR(50) DEFAULT NULL COMMENT ''分类编码'' AFTER name',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 回填存量分类的编码(种子数据只有 4 条:入职/女性/中老年/青少年)
UPDATE pms_category
   SET code = CONCAT('CAT', LPAD(id, 3, '0'))
 WHERE code IS NULL OR code = '';


-- ----------------------------------------------------------------------------
-- 2) pms_store.capacity —— 日容量(前端 prop: capacity)
--    默认 50:门店没填时也能正常下单/排期,不至于 NOT NULL 插入失败
-- ----------------------------------------------------------------------------
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
                  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pms_store'
                    AND COLUMN_NAME = 'capacity');
SET @sql := IF(@has_col = 0,
    'ALTER TABLE pms_store ADD COLUMN capacity INT NOT NULL DEFAULT 50 COMMENT ''日容量(每日可接待人数)'' AFTER phone',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;


-- ----------------------------------------------------------------------------
-- 3) mkt_coupon.deleted —— 逻辑删除(MIS 的 DELETE 只置 1,不物理删)
--    C 端 CouponService 走 @TableLogic 后自动多一个 deleted = 0,行为不变
-- ----------------------------------------------------------------------------
SET @has_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
                  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mkt_coupon'
                    AND COLUMN_NAME = 'deleted');
SET @sql := IF(@has_col = 0,
    'ALTER TABLE mkt_coupon ADD COLUMN deleted TINYINT NOT NULL DEFAULT 0 COMMENT ''逻辑删除''',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;


-- ----------------------------------------------------------------------------
-- 4) 重建 mkt_activity(营销活动)
--    status: 1 启用(展示状态按 start_time / end_time 实时推导) 0 停用(展示为"已结束")
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `mkt_activity` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(100)    NOT NULL COMMENT '活动名称',
  `type`        VARCHAR(20)     NOT NULL DEFAULT '限时折扣' COMMENT '活动类型:限时折扣/套餐立减/满减活动',
  `scope`       VARCHAR(140)    DEFAULT NULL COMMENT '适用范围(展示文本,如"全部门店")',
  `rule_id`     BIGINT UNSIGNED DEFAULT NULL COMMENT '关联 mkt_rule',
  `store_ids`   JSON            COMMENT '适用门店ID数组,空=全部',
  `start_time`  DATETIME        NOT NULL,
  `end_time`    DATETIME        NOT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 1 COMMENT '1启用 0停用(停用展示为已结束)',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_activity_time` (`start_time`,`end_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='活动';


-- ----------------------------------------------------------------------------
-- 5) 重建 mkt_rule(定价规则 / QLExpress 脚本)—— 列与 V1 完全一致
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `mkt_rule` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `rule_code`   VARCHAR(50)     NOT NULL COMMENT '规则编码',
  `rule_name`   VARCHAR(100)    NOT NULL,
  `script`      TEXT            NOT NULL COMMENT 'QLExpress 脚本',
  `priority`    INT             NOT NULL DEFAULT 100 COMMENT '越小越先执行',
  `scope`       TINYINT         NOT NULL DEFAULT 1 COMMENT '1全局 2门店 3套餐',
  `scope_value` VARCHAR(100)    DEFAULT NULL COMMENT '门店ID/套餐ID',
  `start_time`  DATETIME        DEFAULT NULL,
  `end_time`    DATETIME        DEFAULT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  `remark`      VARCHAR(255)    DEFAULT NULL,
  `create_by`   BIGINT UNSIGNED DEFAULT NULL,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`   BIGINT UNSIGNED DEFAULT NULL,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rule_code` (`rule_code`),
  KEY `idx_rule_priority` (`priority`),
  KEY `idx_rule_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='定价规则（QLExpress）';


-- ----------------------------------------------------------------------------
-- 6) 两条演示活动(幂等:同名已存在就不再插)
-- ----------------------------------------------------------------------------
INSERT INTO `mkt_activity` (`name`, `type`, `scope`, `start_time`, `end_time`, `status`)
SELECT '春季体检节·满减', '满减活动', '全部门店', DATE_SUB(NOW(), INTERVAL 7 DAY), DATE_ADD(NOW(), INTERVAL 30 DAY), 1
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM `mkt_activity` WHERE `name` = '春季体检节·满减');

INSERT INTO `mkt_activity` (`name`, `type`, `scope`, `start_time`, `end_time`, `status`)
SELECT '入职季·套餐立减', '套餐立减', '中心店 / 高新店', DATE_ADD(NOW(), INTERVAL 10 DAY), DATE_ADD(NOW(), INTERVAL 40 DAY), 1
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM `mkt_activity` WHERE `name` = '入职季·套餐立减');


-- ----------------------------------------------------------------------------
-- 7) 两条演示定价规则(幂等:按 uk_rule_code 判重)
-- ----------------------------------------------------------------------------
INSERT INTO `mkt_rule` (`rule_code`, `rule_name`, `script`, `priority`, `scope`, `status`, `remark`)
SELECT 'MEMBER_DISCOUNT', '会员 9 折', 'return price * 0.9;', 10, 1, 1, '演示:全局会员折扣'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM `mkt_rule` WHERE `rule_code` = 'MEMBER_DISCOUNT');

INSERT INTO `mkt_rule` (`rule_code`, `rule_name`, `script`, `priority`, `scope`, `status`, `remark`)
SELECT 'FULL_REDUCE_500_100', '满 500 减 100', 'return price >= 500 ? price - 100 : price;', 20, 2, 1, '演示:门店满减'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM `mkt_rule` WHERE `rule_code` = 'FULL_REDUCE_500_100');
