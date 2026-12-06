package com.kangjian.cloud.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 支付配置(kj.pay.*)。
 *
 * yml 里写 gateway-url,这里字段叫 gatewayUrl —— Spring 自动把 kebab-case 映射成 camelCase
 *   (这叫 relaxed binding,不用写 @Value)
 * 嵌套类必须 new 初始化,否则启动时 NPE
 */
@Slf4j
@Data
@Component
@ConfigurationProperties(prefix = "kj.pay")
public class PayProperties {

    /** 当前渠道:mock | alipay(值由 @ConfigurationProperties 从 kj.pay.channel 绑定) */
    private String channel;

    /**
     * 生产环境是否允许 mock 渠道。
     * <p>mock 是本地/演示跑通支付链路的正常做法(prepay 直接返回成功),但它同时意味着
     * 「点一下支付 = 0 元已入账」。只靠一个字符串决定用哪个渠道实现,一旦 prod 漏配
     * PAY_CHANNEL 就会静默退化成 mock —— 所以这里加一道启动断言:
     * 生产环境必须显式配置 alipay,或者显式打开本开关(演示部署)。
     */
    private boolean allowMockInProd = false;

    @Autowired
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private transient Environment environment;

    /** 支付单超时(分钟)(值由 @ConfigurationProperties 从 kj.pay.timeout-minutes 绑定) */
    private Integer timeoutMinutes;

    /** 支付完成后跳回的前端页面(return_url 处理完会 302 到这里) */
    private String frontUrl = "http://localhost:5173/orders";

    /** 支付宝配置 */
    private Alipay alipay = new Alipay();

    /**
     * 启动自检:生产环境禁止静默使用 mock 渠道。
     * <p>绑定完成(@ConfigurationProperties 的 postProcessBeforeInitialization 早于 @PostConstruct)
     * 之后才执行,此时 channel / allowMockInProd 都是 yml 里的真实值。
     */
    @PostConstruct
    void guardMockChannel() {
        boolean mock = !StringUtils.hasText(channel) || "mock".equalsIgnoreCase(channel.trim());
        if (!mock) {
            log.info("[支付] 渠道={}(真实收款,回调地址={})",
                    channel, alipay.getNotifyUrl());
            return;
        }
        if (environment != null && environment.acceptsProfiles(Profiles.of("prod")) && !allowMockInProd) {
            throw new IllegalStateException(
                    "生产环境禁止使用 mock 支付渠道(当前 kj.pay.channel= " + channel + "):"
                            + "mock 下发起支付会直接置为「已支付」,等于 0 元买套餐。"
                            + "请配置 PAY_CHANNEL=alipay;若这是演示部署,"
                            + "请显式设置 PAY_ALLOW_MOCK_IN_PROD=true");
        }
        log.warn("[支付] 当前为 mock 渠道:发起支付直接成功,不会产生真实收款。"
                + "演示 / 本地联调可忽略;真实收款请配置 kj.pay.channel=alipay");
    }

    /**
     * 支付宝配置。
     *
     * 这里【不能】用 @Value:这个嵌套类不是 Spring Bean,
     *   @Value("${gateway-url:...}") 这类注解永远不会生效(连占位符都不会被解析)。
     *   真实值全靠外层 @ConfigurationProperties(prefix = "kj.pay") 的 relaxed binding
     *   从 kj.pay.alipay.* 绑定过来。
     * 所以"键缺失时的默认值"只能写成字段初始化,下面每个默认值都对应原来 @Value 里的 `:xxx`。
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