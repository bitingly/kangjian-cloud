package com.kangjian.cloud.payment.channel;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 退款请求(给渠道的入参)。
 * ★ refundNo 是【退款请求号】,作为渠道退款的幂等键(支付宝的 out_request_no):
 *   同一个退款请求号重复提交,渠道不会重复退钱。
 */
@Data
@Builder
public class RefundContext {

    /** 原支付单号(支付宝的 out_trade_no) */
    private String payNo;

    /** 退款请求号(幂等键) */
    private String refundNo;

    /** 退款金额 */
    private BigDecimal amount;

    /** 退款原因 */
    private String reason;
}