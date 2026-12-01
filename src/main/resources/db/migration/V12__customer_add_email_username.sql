-- ============================================================================
-- V12 · P0-1 修复:cus_customer 补 email / username 两列
--
-- 背景:V1__init.sql 的 cus_customer 只有 phone 一套,没有 email / username;
--       而 CustomerEntity 里 fields 有这两个,AuthService.register / passwordLogin
--       也在读写它们。真实库是靠 docs/登录改造DDL.sql 手工 ALTER 上去的,
--       新机器 flyway migrate 之后没有这两列,注册第一个人就报
--       Unknown column 'email' in 'where clause',注册 + 登录链路直接死。
--
-- 本文件【替代 docs/登录改造DDL.sql】:那份仅作为历史存档保留,不要删除、
-- 也不要再手工执行 —— 结构变更统一由这里表达。
--
-- ★ 幂等:MySQL 8 不支持 ALTER TABLE ... ADD COLUMN IF NOT EXISTS,
--   所以先查 information_schema 判断列 / 索引是否已存在,再用 PREPARE 动态执行,
--   已存在的走 'SELECT 1' 跳过。这样在"手工跑过 docs DDL 的老库"上重放也不报错。
--   写法对齐已有的 V9__drop_uk_appt_order_item.sql。
-- ★ 两个唯一索引都建在可空列上:MySQL 的 UNIQUE 允许多个 NULL,
--   所以库里存量的老数据(NULL)不会互相冲突,不需要先回填。
-- ★ 注意:MySQL 的 DDL 是隐式提交、无法回滚,所以每条语句单独判存在,
--   即使中途失败,最多也只是跳过,不会把库改坏。
-- ============================================================================

-- ① email 列(位置和类型对齐 docs/登录改造DDL.sql:VARCHAR(100) AFTER phone)
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                     WHERE TABLE_SCHEMA = DATABASE()
                       AND TABLE_NAME  = 'cus_customer'
                       AND COLUMN_NAME = 'email');
SET @sql := IF(@col_exists = 0,
    'ALTER TABLE cus_customer ADD COLUMN email VARCHAR(100) DEFAULT NULL COMMENT ''注册邮箱(登录账号之一)'' AFTER phone',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ② username 列(VARCHAR(50) AFTER email)
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                     WHERE TABLE_SCHEMA = DATABASE()
                       AND TABLE_NAME  = 'cus_customer'
                       AND COLUMN_NAME = 'username');
SET @sql := IF(@col_exists = 0,
    'ALTER TABLE cus_customer ADD COLUMN username VARCHAR(50) DEFAULT NULL COMMENT ''用户名(登录账号之一)'' AFTER email',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ③ uk_customer_email:并发注册同一邮箱时由它兜底(AuthService.register 会 catch)
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                     WHERE TABLE_SCHEMA = DATABASE()
                       AND TABLE_NAME   = 'cus_customer'
                       AND INDEX_NAME   = 'uk_customer_email');
SET @sql := IF(@idx_exists = 0,
    'ALTER TABLE cus_customer ADD UNIQUE KEY uk_customer_email (email)',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ④ uk_customer_username:并发抢同一用户名时由它兜底
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                     WHERE TABLE_SCHEMA = DATABASE()
                       AND TABLE_NAME   = 'cus_customer'
                       AND INDEX_NAME   = 'uk_customer_username');
SET @sql := IF(@idx_exists = 0,
    'ALTER TABLE cus_customer ADD UNIQUE KEY uk_customer_username (username)',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
