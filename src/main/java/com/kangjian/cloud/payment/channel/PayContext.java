package com.kangjian.cloud.payment.channel;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class PayContext {
     private String payNo; // 支付单号(会作为支付宝的 out_trade_no)
     private String subject; // 商品标题(支付宝收银台显示给用户看)
     private BigDecimal amount; // 金额
     private String returnUrl; // 用户付完跳回的地址
     private String notifyUrl; // 异步通知地址(可先空着)
}
