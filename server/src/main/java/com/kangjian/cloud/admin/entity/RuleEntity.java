package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 定价规则(mkt_rule,QLExpress 脚本)。由 V16 按 V1 原始 DDL 重建。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_rule")
public class RuleEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 规则编码,唯一索引 uk_rule_code */
    private String ruleCode;

    private String ruleName;

    /** QLExpress 脚本 */
    private String script;

    /** 越小越先执行 */
    private Integer priority;

    /** 1 全局 2 门店 3 套餐 */
    private Integer scope;

    /** 门店 ID / 套餐 ID */
    private String scopeValue;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    /** 1 启用 0 停用 */
    private Integer status;

    private String remark;
}
