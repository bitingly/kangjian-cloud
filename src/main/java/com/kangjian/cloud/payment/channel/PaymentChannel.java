package com.kangjian.cloud.payment.channel;

public interface PaymentChannel {
     // 渠道编码
     String code();
     // 支付
     PayResult prepay(PayContext context);
     // 支付结果查询
     boolean queryPaid(String payNo);

}
