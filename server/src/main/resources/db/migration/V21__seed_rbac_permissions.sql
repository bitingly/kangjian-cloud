-- RBAC:权限点 + 角色授权
--
-- 背景:sys_menu / sys_role_menu / sys_user_role 这三张表是随若依骨架一起建的,
--   实体与 Mapper 也都在(admin/entity/MenuEntity、admin/mapper/RoleMapper ...),
--   但一直没有种子数据、也从来没有代码去读它们 ——
--   结果是"用户-角色"能配、「角色-权限点」是空的,管理端实际上只有
--   AuthInterceptor 那道 role=admin 的粗粒度校验。
--
-- 本脚本做三件事:
--   1) 把 15 个业务域的读/写权限点写成 sys_menu 行(perms = admin:{域}:{read|write});
--   2) 建两个可用的角色:super_admin(内置超管,代码里走 "*" 通配)
--      与 operator(运营专员:能现场履约、不能改商品与定价规则);
--   3) 把两个角色与权限点连起来,并保证内置 admin 账号一定有 super_admin 角色。
--
-- 权限点域名必须与 PermissionInterceptor.DOMAINS 一致,改一处要改两处。
--
-- 幂等:全部用 INSERT ... SELECT ... WHERE NOT EXISTS,重复执行不会产生脏数据
--   (Flyway 只会跑一次,这里是为了兼容"手工改过库"的现场)。

/* ==================== 1. 读权限点 ==================== */

INSERT INTO `sys_menu` (`parent_id`, `name`, `type`, `perms`, `sort`, `visible`, `status`)
SELECT 0, CONCAT(d.label, '-查看'), 'B', CONCAT('admin:', d.code, ':read'), 900, 0, 1
FROM (
              SELECT 'dashboard'   AS code, '工作台'   AS label
    UNION ALL SELECT 'stats',       '数据看板'
    UNION ALL SELECT 'queue',       '叫号队列'
    UNION ALL SELECT 'checkin',     '签到接待'
    UNION ALL SELECT 'report',      '报告'
    UNION ALL SELECT 'appointment', '预约'
    UNION ALL SELECT 'package',     '套餐'
    UNION ALL SELECT 'category',    '分类'
    UNION ALL SELECT 'store',       '门店'
    UNION ALL SELECT 'schedule',    '排班'
    UNION ALL SELECT 'coupon',      '优惠券'
    UNION ALL SELECT 'activity',    '活动'
    UNION ALL SELECT 'rule',        '定价规则'
    UNION ALL SELECT 'customer',    '客户'
    UNION ALL SELECT 'user',        '员工'
) d
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_menu` m WHERE m.`perms` = CONCAT('admin:', d.code, ':read')
);

/* ==================== 2. 写权限点 ==================== */
-- 工作台与数据看板只有查询接口,不给写权限点

INSERT INTO `sys_menu` (`parent_id`, `name`, `type`, `perms`, `sort`, `visible`, `status`)
SELECT 0, CONCAT(d.label, '-编辑'), 'B', CONCAT('admin:', d.code, ':write'), 950, 0, 1
FROM (
              SELECT 'queue'       AS code, '叫号队列' AS label
    UNION ALL SELECT 'checkin',     '签到接待'
    UNION ALL SELECT 'report',      '报告'
    UNION ALL SELECT 'appointment', '预约'
    UNION ALL SELECT 'package',     '套餐'
    UNION ALL SELECT 'category',    '分类'
    UNION ALL SELECT 'store',       '门店'
    UNION ALL SELECT 'schedule',    '排班'
    UNION ALL SELECT 'coupon',      '优惠券'
    UNION ALL SELECT 'activity',    '活动'
    UNION ALL SELECT 'rule',        '定价规则'
    UNION ALL SELECT 'customer',    '客户'
    UNION ALL SELECT 'user',        '员工'
) d
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_menu` m WHERE m.`perms` = CONCAT('admin:', d.code, ':write')
);

/* ==================== 3. 角色 ==================== */

-- 运营专员:现场履约岗(签到/叫号/改预约/传报告/看客户),不能动商品与定价。
-- 为什么不给 super_admin 建行:AdminAccountInitializer 在空库首次启动时会建,
--   而且代码对 role_code = super_admin 直接给通配,不依赖下面的授权行。
INSERT INTO `sys_role` (`role_code`, `role_name`, `data_scope`, `sort`, `status`, `remark`)
SELECT 'operator', '运营专员', 2, 10, 1, '现场履约:签到/叫号/预约/报告;不可修改商品与定价规则'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_role` WHERE `role_code` = 'operator');

/* ==================== 4. 授权 ==================== */

-- super_admin 拿到全部权限点。
--   注意:空库迁移时这个角色还不存在(它由 AdminAccountInitializer 在应用启动后创建),
--   所以新库里这条语句影响 0 行 —— 不影响功能,因为 PermissionService 对 role_code = super_admin
--   直接返回通配 "*",压根不看 sys_role_menu。对"角色已存在但授权行被清空"的老库,这条是修复。
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.`perms` IS NOT NULL AND m.`perms` <> ''
WHERE r.`role_code` = 'super_admin'
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.id AND rm.`menu_id` = m.id);

-- operator:全部读 + 5 个履约写
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.`perms` IS NOT NULL AND m.`perms` <> ''
WHERE r.`role_code` = 'operator'
  AND (
        m.`perms` LIKE 'admin:%:read'
     OR m.`perms` IN ('admin:queue:write', 'admin:checkin:write', 'admin:appointment:write',
                      'admin:report:write', 'admin:customer:write')
      )
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.id AND rm.menu_id = m.id);

/* ==================== 5. 兜底:内置 admin 必须有 super_admin 角色 ==================== */
-- 空库时 sys_user 还是空的(管理员由 AdminAccountInitializer 在启动后创建,它会自己挂角色);
-- 但对已经跑过一段时间的库,如果当初 sys_user_role 被误删,管理员就会被新加的
-- 权限拦截器挡在门外 —— 那种"自己把自己锁了"的故障必须先防住。

INSERT INTO `sys_user_role` (`user_id`, `role_id`)
SELECT u.id, r.id
FROM `sys_user` u
JOIN `sys_role` r ON r.`role_code` = 'super_admin'
WHERE u.`username` = 'admin' AND u.`deleted` = 0
  AND NOT EXISTS (SELECT 1 FROM `sys_user_role` ur WHERE ur.`user_id` = u.id AND ur.`role_id` = r.id);
