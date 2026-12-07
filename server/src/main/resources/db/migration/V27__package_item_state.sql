-- 套餐对检查项的「稀疏例外」表:套餐默认 100% 跟随引用检查组,只有确需差异时才登记一行。
--
-- 为什么不给 pms_item 加一列 is_in_package / 也不做"套餐-检查项"全量关联表:
--   检查项挂在检查组下,一个组被 N 个套餐引用(库存 13 套餐/13 组/26 条引用)。
--   一旦把"套餐包含哪些项"逐行存下来,"引用"就退化成"复制":
--     改一次组 → 要改 N 个套餐的逐行副本;漏改一个套餐,组就和套餐对不上。
--   覆盖率 = 实际被改的套餐数 / N,设计目标越高这个比值越低(未覆盖率 = 1/N → 趋 0),
--   模板的价值(改一处、全体生效)正好被抹平。
--   所以只存"差异"(例外),不存"一致"(跟随)。没记录 = 跟随所属检查组。
--
-- 语义:
--   state=0 排除     本套餐不查该项(项仍在组里,别的套餐照常查)
--   state=1 强制包含 独占加项(该组的项不在本套餐已引用的组里,等于"只给本套餐加一项")
--
-- 与 pms_package_group 的分工:
--   组级差异用 pms_package_group(引不引用这个组) + sub_price(组价);
--   项级差异才用本表。能用"不引用组"表达的就别开项级例外,否则例外会泛滥成第二套结构。
--
-- 幂等:表 / 索引存在就跳过,与 V9(丢索引)、V18 / V22 / V26(加列)的写法一致,可重复执行。
-- 不写种子数据:存量 13 个套餐一律"无例外"(即完全跟随检查组),与改造前输出一致。

CREATE TABLE IF NOT EXISTS `pms_package_item_state` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `package_id`  BIGINT UNSIGNED NOT NULL,
  `item_id`     BIGINT UNSIGNED NOT NULL,
  `state`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0=排除(本套餐不查该项) 1=强制包含(独占加项)',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pkg_item` (`package_id`, `item_id`),
  KEY `idx_pkg_item_pkg` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='套餐对单项的稀疏例外;无记录=跟随所属检查组';

-- 唯一索引:同一套餐同一项只能有一条例外(state 既是 0 又是 1 无法解释)。
-- 上面的 CREATE 已经带上它;这里再判一次,是为了兼容"历史上手工建过同名表但缺索引"的库。
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pms_package_item_state'
                   AND INDEX_NAME = 'uk_pkg_item');
SET @sql := IF(@exists = 0,
  'ALTER TABLE `pms_package_item_state` ADD UNIQUE KEY `uk_pkg_item` (`package_id`, `item_id`)',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 按套餐查例外的覆盖索引进 uk_pkg_item 的最左前缀即可,但显式留一个单列索引,
-- 是为了让"删该套餐全部例外 / 按套餐回显"这两条查询的执行计划不依赖唯一键的列顺序。
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pms_package_item_state'
                   AND INDEX_NAME = 'idx_pkg_item_pkg');
SET @sql := IF(@exists = 0,
  'ALTER TABLE `pms_package_item_state` ADD KEY `idx_pkg_item_pkg` (`package_id`)',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
