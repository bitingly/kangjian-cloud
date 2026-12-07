-- 结构化体检报告:医生录入 + POI 导出
--
-- 背景:报告链路在 V18 被简化成「体检机构出 PDF → 管理端上传 → C 端下载原件」,
--   app_report_item 表被保留但不再写入,报告页只展示一个文件。
--   代价是丢掉了早期设计里最有说服力的一段:按套餐自动生成录入模板 → 医生逐项录结果
--   → 系统按参考范围判异常 → 导出标准化报告。
--
-- 本脚本只补"数据基础",不改已有语义:
--   1) app_report_item 加 item_id / result_type ——
--      录入时要知道这一项对应 pms_item 的哪一行(以后能按项目统计),
--      result_type 决定异常判定走"数值比区间"还是"定性看阴阳";
--   2) app_report 加 conclusion / advice —— 总检结论与健康建议,是报告的最后一段;
--   3) 补操作日志的读权限点(运营看不了别人的审计流水,只给超管)。
--
-- 【刻意不改的】app_report.status 仍是文件状态(0待上传 1上传中 2已上传 3失败),
--   录入进度放在 app_exam_record.status(0未开始 1录入中 2待审核 3已审核)。
--   两个状态各管一件事,已经上线的「报告上传」页不用跟着改语义。
--
-- 全部写成幂等(列已存在就跳过),与 V9 / V18 的做法保持一致。

/* ==================== 1. app_report_item ==================== */

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report_item'
                   AND COLUMN_NAME = 'item_id') = 0,
  'ALTER TABLE `app_report_item` ADD COLUMN `item_id` BIGINT UNSIGNED DEFAULT NULL COMMENT ''pms_item.id(录入来源,历史数据为空)'' AFTER `report_id`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report_item'
                   AND COLUMN_NAME = 'result_type') = 0,
  'ALTER TABLE `app_report_item` ADD COLUMN `result_type` TINYINT NOT NULL DEFAULT 1 COMMENT ''1数值 2阴阳性 3文本 4图片(快照自 pms_item)'' AFTER `ref_range`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 同一份报告里同一个检查项只能有一行:录入是"全量覆盖",但库里不允许出现重复项
SET @sql := IF((SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report_item'
                   AND INDEX_NAME = 'uk_report_item') = 0,
  'ALTER TABLE `app_report_item` ADD UNIQUE KEY `uk_report_item` (`report_id`, `item_id`)',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

/* ==================== 2. app_report ==================== */

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'conclusion') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `conclusion` VARCHAR(1000) DEFAULT NULL COMMENT ''总检结论'' AFTER `uploaded_time`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'advice') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `advice` VARCHAR(1000) DEFAULT NULL COMMENT ''健康建议'' AFTER `conclusion`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'exam_doctor') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `exam_doctor` VARCHAR(50) DEFAULT NULL COMMENT ''主检医生(导出报告签字用)'' AFTER `advice`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

/* ==================== 3. 操作日志读权限点 ==================== */
-- 审计流水能看出"谁在什么时候改了哪个套餐",不属于日常运营的可见范围,
-- 因此只登记权限点、不授予 operator;super_admin 走代码里的 "*" 通配。

INSERT INTO `sys_menu` (`parent_id`, `name`, `type`, `perms`, `sort`, `visible`, `status`)
SELECT 0, '操作日志-查看', 'B', 'admin:oper-log:read', 990, 0, 1
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_menu` m WHERE m.`perms` = 'admin:oper-log:read'
);
