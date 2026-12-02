package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 部门 / 机构(sys_dept)。MIS「部门管理」页用。
 * 表里有 create_time / update_time / deleted → 继承 BaseEntity(逻辑删除)。
 * create_by / update_by 这两列不映射:MIS 这是第 1 批,还没有操作人留痕的需求。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_dept")
public class DeptEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 父部门 ID,0 表示顶级(总部) */
    private Long parentId;

    /** 祖级列表,如 "0,1" —— NOT NULL DEFAULT '',插入时要给空串 */
    private String ancestors;

    /** 部门名称 */
    private String name;

    /** 类型:HQ 总部 / STORE 门店 / DEPT 科室 */
    private String type;

    /** 排序,越小越靠前 */
    private Integer sort;

    /** 负责人 */
    private String leader;

    /** 联系电话 */
    private String phone;

    /** 状态:1 启用 0 停用 */
    private Integer status;
}
