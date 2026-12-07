-- 重建 sys_oper_log:V20 删的表,现在有真实用途了
--
-- V20 删它的理由写在那个脚本里:"没有操作日志切面,也没有日志页,只有一张空表"。
-- 那个判断在当时是对的。现在 OperLogAspect + OperLogController + MIS「操作日志」页
-- 都补齐了,这张表重新成为必需 —— 管理端谁改了套餐价、谁删了门店,靠它追溯。
--
-- 宁可新增一个迁移也不改 V20:
--   Flyway 已经执行过的脚本再动内容,校验和会不匹配,所有跑过 V20 的库
--   (包括测试库和开发库)启动时都会直接失败,得手工 repair 才能恢复。
--   新加一个 V23 是"顺序执行、谁都不用 repair"的做法。
--
-- 表结构与 V1 里那份保持一致(字段名与 OperLogEntity 一一对应),
-- 唯一的增量是 deleted 列不加 —— 日志只追加,不做逻辑删除,按时间归档。

CREATE TABLE IF NOT EXISTS `sys_oper_log` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `title`          VARCHAR(100)    NOT NULL COMMENT '模块标题',
  `business_type`  TINYINT         NOT NULL DEFAULT 0 COMMENT '0其他 1新增 2修改 3删除 4查询',
  `method`         VARCHAR(200)    DEFAULT NULL COMMENT '类名#方法名',
  `request_method` VARCHAR(10)     DEFAULT NULL,
  `request_uri`    VARCHAR(255)    DEFAULT NULL,
  `oper_id`        BIGINT UNSIGNED DEFAULT NULL,
  `oper_name`      VARCHAR(50)     DEFAULT NULL,
  `dept_name`      VARCHAR(50)     DEFAULT NULL,
  `ip`             VARCHAR(64)     DEFAULT NULL,
  `params`         TEXT            COMMENT '请求参数(已脱敏)',
  `status`         TINYINT         NOT NULL DEFAULT 1 COMMENT '0失败 1成功',
  `error_msg`      VARCHAR(2000)   DEFAULT NULL,
  `cost_ms`        INT             DEFAULT NULL,
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_oper_time` (`create_time`),
  KEY `idx_oper_id` (`oper_id`),
  KEY `idx_oper_title` (`title`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='操作日志';
