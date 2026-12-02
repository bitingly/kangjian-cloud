package com.kangjian.cloud.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退款单(oms_refund)。
 * ★ 退款不是"把订单 pay_status 改成 2"就完事 —— 真实项目要有一条退款流水:
 *   金额、原因、审核人、退款时间、网关退款流水号(对账用)。
 */
@Data
@TableName("oms_refund")
public class RefundEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String refundNo;

    private Long orderId;

    private Long payId;

    private BigDecimal amount;

    private String reason;

    /** 0待审核 1已通过 2已驳回 3已退款 */
    private Integer status;

    private Long auditBy;

    private LocalDateTime auditTime;

    private String auditRemark;

    private LocalDateTime refundTime;

    /** 退款网关流水 */
    private String tradeNo;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}