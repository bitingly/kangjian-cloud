package com.kangjian.cloud.config;

import lombok.Data;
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

    /**
     * 支付宝配置。
     *
     * ★ 这里【不能】用 @Value:这个嵌套类不是 Spring Bean,
     *   @Value("${gateway-url:...}") 这类注解永远不会生效(连占位符都不会被解析)。
     *   真实值全靠外层 @ConfigurationProperties(prefix = "kj.pay") 的 relaxed binding
     *   从 kj.pay.alipay.* 绑定过来。
     * ★ 所以"键缺失时的默认值"只能写成字段初始化,下面每个默认值都对应原来 @Value 里的 `:xxx`。
     */
    @Data
    public static class Alipay {
        /** 支付宝网关(原 @Value 默认值)。沙箱:https://openapi-sandbox.dl.alipaydev.com/gateway.do */
        private String gatewayUrl = "https://openapi-sandbox.dl.alipaydev.com/gateway.do";

        /** 应用ID(原 @Value 默认值:空字符串) */
        private String appId = "";

        /** 应用私钥(RSA2)(原 @Value 默认值:空字符串) */
        private String privateKey = "";

        /** 支付宝公钥(原 @Value 默认值:空字符串) */
        private String alipayPublicKey = "";

        /** 回调URL(原 @Value 默认值:空字符串) */
        private String returnUrl = "";

        /** 通知URL(原 @Value 默认值:空字符串) */
        private String notifyUrl = "";

        /** 字符集(原 @Value 默认值:UTF-8) */
        private String charset = "UTF-8";

        /** 签名类型(原 @Value 默认值:RSA2) */
        private String signType = "RSA2";
    }
}