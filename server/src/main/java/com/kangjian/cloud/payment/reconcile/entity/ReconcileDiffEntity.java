package com.kangjian.cloud.payment.reconcile.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 对账差异(oms_reconcile_diff)。
 *
 * <p>对账任务只往这张表写,不修任何业务数据 ——
 * 自动修会把"回调丢了"这种真实故障变成"每天凌晨被悄悄改对",
 * 故障一直存在却没人知道,直到某天金额对不上。
 *
 * <p>status 由人工流转:0 待处理 → 1 已确认(已补单/已报警) / 2 已忽略(渠道延迟等)。
 */
@Data
@TableName("oms_reconcile_diff")
public class ReconcileDiffEntity {

    /** 0 待处理 */
    public static final int STATUS_PENDING = 0;
    /** 1 已确认处理 */
    public static final int STATUS_CONFIRMED = 1;
    /** 2 已忽略(确认无风险) */
    public static final int STATUS_IGNORED = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 对账业务日 */
    private LocalDate billDate;

    /** 差异类型,取值见 ReconcileDiffType */
    private String diffType;

    private String orderNo;

    private String payNo;

    private String tradeNo;

    /** 本地记录的金额 */
    private BigDecimal localAmount;

    /** 渠道侧金额(本地自检类差异为 null) */
    private BigDecimal channelAmount;

    /** 差异明细说明,给人看的 */
    private String detail;

    /** 0待处理 1已确认 2已忽略 */
    private Integer status;

    /** 处理结论 */
    private String handleRemark;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
