package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 菜单 / 按钮(sys_menu)。MIS「菜单管理」页用。
 * ★ 注意:表里的列叫 name,但前端列的 prop 是 menuName —— 由 MenuAdminHandler 做映射。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_menu")
public class MenuEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 父菜单 ID,0 表示顶级 */
    private Long parentId;

    /** 菜单 / 按钮名称 */
    private String name;

    /** 类型:M 目录 / F 菜单 / B 按钮 */
    private String type;

    /** 路由地址 */
    private String path;

    /** 组件路径 */
    private String component;

    /** 权限标识,如 product:package:add */
    private String perms;

    private String icon;

    /** 排序 */
    private Integer sort;

    /** 是否显示:1 显示 0 隐藏 */
    private Integer visible;

    /** 状态:1 启用 0 停用 */
    private Integer status;
}
