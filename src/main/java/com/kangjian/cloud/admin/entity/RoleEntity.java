package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 角色(sys_role)。MIS「角色管理」页用。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_role")
public class RoleEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 角色编码,唯一索引 uk_role_code */
    private String roleCode;

    /** 角色名称 */
    private String roleName;

    /** 数据范围:1 全部 2 本门店 3 本人 */
    private Integer dataScope;

    /** 排序 */
    private Integer sort;

    /** 状态:1 启用 0 停用 */
    private Integer status;

    private String remark;
}
