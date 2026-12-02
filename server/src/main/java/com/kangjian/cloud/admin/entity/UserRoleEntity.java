package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 用户-角色关联(sys_user_role)。
 * 没有 create_time / deleted 列 → 不继承 BaseEntity(否则 MP 会拼 deleted = 0 直接报 Unknown column)。
 */
@Data
@TableName("sys_user_role")
public class UserRoleEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long roleId;
}
