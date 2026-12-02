package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 角色-菜单关联(sys_role_menu)。「角色管理」的 menuCount 从这里统计。 */
@Data
@TableName("sys_role_menu")
public class RoleMenuEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roleId;

    private Long menuId;
}
