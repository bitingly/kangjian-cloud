package com.kangjian.cloud.payment.service;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 一次待执行的退款任务(P0-9 的事务拆分用)。
 *
 * ★ 它是在【事务 A 已提交之后】交给 RefundExecutor 的:此时退款单已经是 status=0 处理中,
 *   订单还没动。渠道退款成功/失败,再各自用一个新事务收尾。
 * ★ 这里存的都是"值"(id / 号码 / 金额),不持有实体对象 —— 跨事务传实体容易出现脏读。
 */
@Data
@Builder
public class RefundTask {

    /** 订单 id */
    private Long orderId;

    /** 订单号(只用于日志) */
    private String orderNo;

    /** 支付单 id(oms_refund.pay_id) */
    private Long payId;

    /** 原支付单号 = 渠道的 out_trade_no */
    private String payNo;

    /** 当初付款用的渠道(ALIPAY / MOCK),来自支付单而不是全局配置 */
    private String channelCode;

    /** 退款金额(等于当初实付金额) */
    private BigDecimal amount;

    /** 退款原因 */
    private String reason;

    /** 退款单 id */
    private Long refundId;

    /** 退款请求号 = 渠道的 out_request_no(幂等键) */
    private String refundNo;

    /** 要顺带取消的预约 id(可空) */
    private Long apptId;

    /** 预约对应的排班 id(可空,归还号源用) */
    private Long scheduleId;
}
