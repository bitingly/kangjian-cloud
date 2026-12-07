-- RBAC:修复「管理员登录后全站 403 / 侧边栏空白」
--
-- 现象:老库(先有 admin 账号、后加 RBAC)登录成功,但 permissions 是空数组,
--   管理端所有菜单被前端按权限点过滤掉,所有写接口 403。
--
-- 原因:V21 的兜底挂接是这样写的 ——
--       INSERT INTO sys_user_role SELECT u.id, r.id
--       FROM sys_user u JOIN sys_role r ON r.role_code = 'super_admin' ...
--   而 super_admin 角色并不由 V21 创建(注释里写明交给 AdminAccountInitializer),
--   初始化器又只在 sys_user 全表为空时才跑。这个库的 admin 账号比 RBAC 早,
--   sys_user 非空 → 初始化器直接 return → super_admin 角色不存在 →
--   JOIN 命中 0 行 → admin 一个角色都没有 → permsOf() 返回空集合。
--
--   V21 想防"自己把自己锁了",但兜底的 JOIN 依赖角色已存在,恰好漏掉了
--   最容易出事的这一类库。本脚本补齐这三步,顺序不能反。
--
-- 幂等:每步都是 INSERT ... SELECT ... WHERE NOT EXISTS。

/* ==================== 1. 角色必须存在(不依赖应用启动) ==================== */

INSERT INTO `sys_role` (`role_code`, `role_name`, `data_scope`, `sort`, `status`, `remark`)
SELECT 'super_admin', '超级管理员', 1, 0, 1, '内置超管:权限点通配 *(V25 补齐)'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_role` WHERE `role_code` = 'super_admin');

/* ==================== 2. 角色必须拥有全部权限点 ==================== */
-- 代码对 role_code = super_admin 直接给 "*",这张表其实可省;
-- 但角色管理页要能回显"这个角色有哪些权限",空授权表会让它看着像个废角色。

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.`perms` IS NOT NULL AND m.`perms` <> ''
WHERE r.`role_code` = 'super_admin'
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.id AND rm.`menu_id` = m.id);

/* ==================== 3. 内置 admin 挂上 super_admin ==================== */

INSERT INTO `sys_user_role` (`user_id`, `role_id`)
SELECT u.id, r.id
FROM `sys_user` u
JOIN `sys_role` r ON r.`role_code` = 'super_admin'
WHERE u.`username` = 'admin' AND u.`deleted` = 0
  AND NOT EXISTS (SELECT 1 FROM `sys_user_role` ur WHERE ur.`user_id` = u.id AND ur.`role_id` = r.id);
