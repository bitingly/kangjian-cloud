package com.kangjian.cloud.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.MenuEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface MenuMapper extends BaseMapper<MenuEntity> {

    /**
     * 用户拥有的权限点(去重、只取启用中的角色与菜单)。
     *
     * <p>JOIN 的顺序就是数据模型的顺序:sys_user_role 把人挂到角色上,
     * sys_role_menu 把角色挂到权限点上。用户没有任何角色时返回空集合 ——
     * 调用方(PermissionService)据此判定"无权限",不做隐式放行。
     *
     * <p>写成注解而不是 XML:只在一处使用、没有动态条件,放进 XML 反而要多跳一个文件。
     */
    @Select("""
            SELECT DISTINCT m.perms
            FROM sys_menu m
            JOIN sys_role_menu rm ON rm.menu_id = m.id
            JOIN sys_role r       ON r.id = rm.role_id
            JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId}
              AND m.status = 1 AND m.deleted = 0
              AND r.status = 1 AND r.deleted = 0
              AND m.perms IS NOT NULL AND m.perms <> ''
            """)
    List<String> selectPermsByUserId(@Param("userId") Long userId);
}
