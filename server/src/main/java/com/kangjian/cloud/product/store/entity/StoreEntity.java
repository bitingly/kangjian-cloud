package com.kangjian.cloud.product.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 体检门店(表 pms_store)。
 * 注意:business_hours → businessHours 是驼峰映射的典型例子,写成 businessHours 才对。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("pms_store")
public class StoreEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属部门 ID(对应 sys_dept) */
    private Long deptId;

    /** 门店名称 */
    private String name;

    /** 门店地址 */
    private String address;

    /** 联系电话 */
    private String phone;

    /**
     * 日容量(每日可接待人数)。V16__restore_mkt_activity_rule_and_admin_columns.sql 新增的列:
     * MIS 门店页的"日容量"用它,C 端 StoreVo 不暴露,不受影响。
     */
    private Integer capacity;

    /** 营业时间,如 08:00-17:00 */
    private String businessHours;

    /** 经度 decimal(10,6) → BigDecimal */
    private BigDecimal longitude;

    /** 纬度 decimal(10,6) → BigDecimal */
    private BigDecimal latitude;

    /** 状态:1 营业 0 停业 */
    private Integer status;
}