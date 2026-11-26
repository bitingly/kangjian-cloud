package com.kangjian.cloud.payment.channel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component("mock")
public class MockPaymentChannel implements PaymentChannel {
    @Override
    public String code() {
        return "MOCK";
    }
    @Override
    public PayResult prepay(PayContext context) {
        return PayResult.done(true);
    }
    @Override
    public boolean queryPaid(String payNo) {
        return false;
    }
}
