-- 清理管理端明确不用的表
--
-- 这三张表在 V1 里随若依骨架一起建了,但这套管理端从头到尾没有对应的
-- Handler / 页面 / 注入点:
--   sys_oper_log   没有操作日志切面,也没有日志页,只有一张空表
--   sys_dict_type  只用到字典值(sys_dict_data),字典"类型"这一层没有入口
--   sys_role_dept   角色的数据权限范围(按部门)未实现,从未写入过一行
--
-- sys_dept / sys_role / sys_menu / sys_user_role / sys_role_menu / sys_dict_data
-- 保留:列表页的名称聚合、员工分角色、门店挂部门都还在用它们。
DROP TABLE IF EXISTS sys_oper_log;
DROP TABLE IF EXISTS sys_dict_type;
DROP TABLE IF EXISTS sys_role_dept;
