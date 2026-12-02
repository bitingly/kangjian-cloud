package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 营销活动(mkt_activity)。由 V16 按 V1 原始 DDL 重建,只多了 deleted 与 scope 两列。
 * ★ type 是 VARCHAR 存中文(限时折扣 / 套餐立减 / 满减活动):
 *   前端就是这么传的,V1 的 tinyint(1满减/2折扣/3时段特惠)映射不上一一对应。
 * ★ 展示状态(进行中 / 未开始 / 已结束)是按 start_time / end_time 实时推导的,
 *   status 列只表示"启用 / 停用",推导逻辑在 ActivityAdminHandler 里。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_activity")
public class ActivityEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    /** 活动类型(中文) */
    private String type;

    /** 适用范围(展示文本) */
    private String scope;

    private Long ruleId;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    /** 1 启用 0 停用 */
    private Integer status;
}
