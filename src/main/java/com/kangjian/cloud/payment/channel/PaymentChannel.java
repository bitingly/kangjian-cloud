package com.kangjian.cloud.payment.channel;

public interface PaymentChannel {
     String code();
     PayResult prepay(PayContext context);
     boolean queryPaid(String payNo);

}
