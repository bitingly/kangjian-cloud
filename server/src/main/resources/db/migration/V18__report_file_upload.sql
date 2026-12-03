-- 体检报告改成「管理端上传 PDF 原件 → C 端下载原件」:
--   报告内容由体检机构出具,系统不再拼文本/生成 docx/PDF,只保存文件的元数据。
--   file_id 保留但不再使用(file_path 存相对 kj.report.upload-dir 的文件名,换目录不用改库)。
-- ★ 写成幂等:列已存在就跳过(参考 V9 的 information_schema + PREPARE 写法)
SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'file_path') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `file_path` VARCHAR(255) DEFAULT NULL COMMENT ''报告文件(相对 kj.report.upload-dir 的文件名)'' AFTER `file_id`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'file_name') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `file_name` VARCHAR(255) DEFAULT NULL COMMENT ''上传时的原始文件名(下载展示用)'' AFTER `file_path`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'file_size') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `file_size` BIGINT DEFAULT NULL COMMENT ''文件大小(字节)'' AFTER `file_name`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'uploaded_by') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `uploaded_by` BIGINT DEFAULT NULL COMMENT ''上传人(sys_user.id)'' AFTER `file_size`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_report'
                   AND COLUMN_NAME = 'uploaded_time') = 0,
  'ALTER TABLE `app_report` ADD COLUMN `uploaded_time` DATETIME DEFAULT NULL COMMENT ''上传时间'' AFTER `uploaded_by`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
