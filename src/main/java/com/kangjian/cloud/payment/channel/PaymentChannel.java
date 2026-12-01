package com.kangjian.cloud.payment.channel;

import java.math.BigDecimal;

public interface PaymentChannel {
     // 渠道编码
     String code();
     // 支付
     PayResult prepay(PayContext context);
     // 支付结果查询
     boolean queryPaid(String payNo);

    /**
     * 退款。
     * ★ 和支付一样是"渠道能力":mock 直接成功,支付宝调 alipay.trade.refund
     * ★ refundNo 作为幂等键(out_request_no),重复请求不会重复退钱
     */
    RefundResult refund(RefundContext ctx);

    /**
     * 查询渠道侧【实收金额】(P1-19)。
     *
     * ★ 为什么默认方法:这是"可选能力"。给 default 返回 null,
     *   所有已有/未来的渠道实现都不用改;拿不到金额的渠道(P1-19 之前的 mock)就退化成
     *   "只比对支付单金额 vs 订单应付金额",不会因为加了这个方法而编译不过。
     * ★ 语义:
     *     - 渠道确认【已支付】→ 返回实收金额(支付宝 alipay.trade.query 的 total_amount)
     *     - 未支付 / 查不到 / 渠道根本给不出金额 → 返回 null
     *   调用方(PaymentService.markPaid)只在非 null 时才做"实收 vs 应付"比对。
     *
     * @param payNo 支付单号(= 渠道的 out_trade_no)
     * @return 实收金额;拿不到就 null
     */
    default BigDecimal queryPaidAmount(String payNo) {
        return null;
    }

}
