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
     * 和支付一样是"渠道能力":mock 直接成功,支付宝调 alipay.trade.refund
     * refundNo 作为幂等键(out_request_no),重复请求不会重复退钱
     */
    RefundResult refund(RefundContext ctx);

    /**
     * 查询渠道侧实收金额。
     * <p>
     * 设计为 default 方法:属于可选能力,返回 null 表示渠道给不出金额,
     * 已有和未来的实现都无需改动。调用方只在非 null 时做"实收 vs 应付"比对。
     * <p>
     * 返回值:渠道确认已支付 → 实收金额(支付宝 alipay.trade.query 的 total_amount);
     * 未支付 / 查不到 / 渠道不支持 → null。
     *
     * @param payNo 支付单号(= 渠道的 out_trade_no)
     * @return 实收金额,拿不到为 null
     */
    default BigDecimal queryPaidAmount(String payNo) {
        return null;
    }

}
