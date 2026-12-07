package com.kangjian.cloud.pricing;

import java.math.BigDecimal;

/**
 * 一条规则的作用记录:改前价 → 改后价。
 *
 * <p>下单时随整单快照一起落库,事后能回答"这单为什么收这个价"——
 * 规则改过、停用、调了优先级之后,光看订单表的三个金额是倒推不出来的。
 *
 * @param ruleCode 规则编码
 * @param ruleName 规则名称
 * @param before   本条规则执行前的金额
 * @param after    本条规则执行后的金额(before 与 after 相等表示命中但没改变金额)
 */
public record RuleHit(String ruleCode, String ruleName, BigDecimal before, BigDecimal after) {
}
