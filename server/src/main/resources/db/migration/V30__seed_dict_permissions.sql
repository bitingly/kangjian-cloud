-- 检查组 / 检查项字典的权限点(group / item 两个域)
--
-- 【为什么需要】
-- 检查组与检查项在取消「专属组」后成为纯字典,只能由 MIS 字典页维护(见 V29 的说明)。
-- PermissionInterceptor 按 /api/admin/{域} + 请求方法推导权限点,
-- 而 DOMAINS 里没有 group / item —— 未登记的域会「记 warn 后放行」,
-- 结果是任何 admin 角色的账号都能改检查项字典,包括只做现场履约的 operator。
-- 字典是所有套餐的基础数据,写权限必须收紧。
--
-- 【授权策略】
--   super_admin:全部(它走 "*" 通配,这里只是把授权行补齐,防止被误清空后无权限)
--   operator   :只给读。改检查项属于商品维护,不属于现场履约岗的职责
--
-- 幂等:INSERT ... SELECT ... WHERE NOT EXISTS,与 V21 写法一致。

/* ==================== 1. 读权限点 ==================== */

INSERT INTO `sys_menu` (`parent_id`, `name`, `type`, `perms`, `sort`, `visible`, `status`)
SELECT 0, CONCAT(d.label, '-查看'), 'B', CONCAT('admin:', d.code, ':read'), 900, 0, 1
FROM (
              SELECT 'group' AS code, '检查组' AS label
    UNION ALL SELECT 'item',           '检查项'
) d
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_menu` m WHERE m.`perms` = CONCAT('admin:', d.code, ':read')
);

/* ==================== 2. 写权限点 ==================== */

INSERT INTO `sys_menu` (`parent_id`, `name`, `type`, `perms`, `sort`, `visible`, `status`)
SELECT 0, CONCAT(d.label, '-编辑'), 'B', CONCAT('admin:', d.code, ':write'), 950, 0, 1
FROM (
              SELECT 'group' AS code, '检查组' AS label
    UNION ALL SELECT 'item',           '检查项'
) d
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_menu` m WHERE m.`perms` = CONCAT('admin:', d.code, ':write')
);

/* ==================== 3. 授权 ==================== */

-- super_admin:补齐授权行(代码里对 super_admin 直接给通配 "*",不依赖这张表;
-- 这里是为了防止「授权行被误清空」时权限快照与菜单对不上)
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.`perms` IN ('admin:group:read', 'admin:group:write',
                                   'admin:item:read', 'admin:item:write')
WHERE r.`role_code` = 'super_admin'
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.id AND rm.`menu_id` = m.id);

-- operator:只给读。字典写权限属于商品维护岗,不给现场履约岗。
--   它能看检查项(录报告、核对项目时需要),但不能改。
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.`perms` IN ('admin:group:read', 'admin:item:read')
WHERE r.`role_code` = 'operator'
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.id AND rm.`menu_id` = m.id);
