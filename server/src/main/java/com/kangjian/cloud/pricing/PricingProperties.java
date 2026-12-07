package com.kangjian.cloud.pricing;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 定价引擎配置(kj.pricing.*)。
 *
 * <p>规则脚本是【管理员在 MIS 里手写】的,属于"可信但不保证正确"的输入:
 * 能写出死循环、能写错类型、能引用不存在的变量。所以下面三个限制不是可选项:
 * 超时、单次最多执行几条、以及一个总开关(出问题时能立刻退回"只认优惠券")。
 */
@Data
@Component
@ConfigurationProperties(prefix = "kj.pricing")
public class PricingProperties {

    /** 总开关。关掉后下单不执行任何规则,金额只按套餐价 - 优惠券计算 */
    private boolean enabled = true;

    /**
     * 单条脚本的执行超时(毫秒)。
     * 规则只做加减乘除,正常在 1ms 内返回;给到 100ms 已经非常宽松,
     * 主要用来卡住 `while(true)` 这类写错导致的下单线程被占死。
     */
    private long timeoutMillis = 100;

    /**
     * 一次下单最多执行多少条规则。
     * 规则表是小配置表,但管理端没有"最多配几条"的约束;
     * 这里兜一道,避免有人配了 200 条规则把每次下单拖成秒级。
     */
    private int maxRules = 20;
}
