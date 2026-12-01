package com.kangjian.cloud.payment.channel;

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

}
