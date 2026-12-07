package com.kangjian.cloud.pricing;

import java.math.BigDecimal;
import java.util.List;

/**
 * 规则链执行结果。
 *
 * @param price    规则链跑完后的金额(≤ 入参原价,永不小于 0)
 * @param discount 规则优惠合计 = 原价 - price
 * @param hits     按执行顺序记录的命中明细,未命中的规则不在里面
 */
public record PricingResult(BigDecimal price, BigDecimal discount, List<RuleHit> hits) {

    /** 没有任何规则参与时的结果:金额原样返回,discount=0 */
    public static PricingResult none(BigDecimal price) {
        BigDecimal p = price == null ? BigDecimal.ZERO : price;
        return new PricingResult(p, BigDecimal.ZERO, List.of());
    }
}
