package com.kangjian.cloud.product.category.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 套餐分类(表 pms_category)。
 * 数据库字段 → Java 字段(下划线转驼峰,MyBatis-Plus 自动映射):
 *   parent_id → parentId,create_time/update_time/deleted 在 BaseEntity 里
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("pms_category")
public class CategoryEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 父分类 ID,0 表示顶级 */
    private Long parentId;

    /** 分类名称,如"入职体检" */
    private String name;

    /**
     * 分类编码(如 CAT001)。V16__restore_mkt_activity_rule_and_admin_columns.sql 新增的列:
     * MIS 分类页要展示/编辑它,C 端 CategoryVo 不暴露,不受影响。
     */
    private String code;

    /** 排序值,越小越靠前 */
    private Integer sort;

    /** 图标 */
    private String icon;

    /** 状态:1 上架 0 下架 */
    private Integer status;
}