package com.kangjian.cloud.payment.channel;

import java.math.BigDecimal;

/**
 * 渠道账单里的一笔流水(对账用)。
 *
 * <p>对账要把「渠道侧的账」和「本地的账」逐笔比对,所以两边的字段要能对齐:
 * payNo 对应本地的支付单号(支付宝的 out_trade_no),tradeNo 对应渠道交易号。
 *
 * <p>用 record 而不是普通类:对账只是搬运数据,不需要可变状态,record 天然不可变 + 自带 equals/toString,
 * 排查时打日志能直接看到内容。
 *
 * @param payNo    支付单号(= 渠道的 out_trade_no)
 * @param tradeNo  渠道交易号
 * @param amount   渠道侧金额
 * @param paid     渠道是否认为这笔已支付
 * @param refunded 渠道是否认为这笔已退款
 */
public record ChannelBill(String payNo, String tradeNo, BigDecimal amount, boolean paid, boolean refunded) {
}
