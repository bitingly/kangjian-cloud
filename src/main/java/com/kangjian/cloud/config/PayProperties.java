package com.kangjian.cloud.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付配置(kj.pay.*)。
 *
 * ★ yml 里写 gateway-url,这里字段叫 gatewayUrl —— Spring 自动把 kebab-case 映射成 camelCase
 *   (这叫 relaxed binding,不用写 @Value)
 * ★ 嵌套类必须 new 初始化,否则启动时 NPE
 */
@Data
@Component
@ConfigurationProperties(prefix = "kj.pay")
public class PayProperties {

    /** 当前渠道:mock | alipay(值由 @ConfigurationProperties 从 kj.pay.channel 绑定) */
    private String channel;

    /** 支付单超时(分钟)(值由 @ConfigurationProperties 从 kj.pay.timeout-minutes 绑定) */
    private Integer timeoutMinutes;

    /** 支付完成后跳回的前端页面(return_url 处理完会 302 到这里) */
    private String frontUrl = "http://localhost:5173/orders";

    /** 支付宝配置 */
    private Alipay alipay = new Alipay();

    @Data
    public static class Alipay {
        /** 沙箱:https://openapi-sandbox.dl.alipaydev.com/gateway.do */
        @Value("${gateway-url:https://openapi-sandbox.dl.alipaydev.com/gateway.do}")
        private String gatewayUrl;
        /** 应用ID */
        @Value("${app-id:}")
        private String appId;
        /** 应用私钥(RSA2) */
        @Value("${private-key:}")
        private String privateKey;
        /** 支付宝公钥 */
        @Value("${alipay-public-key:}")
        private String alipayPublicKey;
        /** 回调URL */
        @Value("${return-url:}")
        private String returnUrl;
        /** 通知URL */
        @Value("${notify-url:}")
        private String notifyUrl;
        /** 字符集 */
        @Value("${charset:UTF-8}")
        private String charset;
        /** 签名类型 */
        @Value("${sign-type:RSA2}")
        private String signType;
    }
}