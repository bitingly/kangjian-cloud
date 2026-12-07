package com.kangjian.cloud.pricing;

import com.kangjian.cloud.admin.entity.RuleEntity;
import com.kangjian.cloud.pricing.mapper.PricingRuleMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * 定价引擎单元测试。
 *
 * <p>真实跑 QLExpress(不 mock 表达式求值)—— 引擎要保证的东西全在"脚本会返回什么"上,
 * mock 掉执行器等于把这层保障测没了。规则表用 Mockito 给。
 *
 * <p>覆盖的是四个边界 + 两个作用范围:
 * 串行作用顺序 / 只降不升 / 不为负 / 异常跳过 / 生效时间 / 门店范围。
 */
@ExtendWith(MockitoExtension.class)
class PricingRuleEngineTest {

    @Mock
    private PricingRuleMapper ruleMapper;

    private PricingProperties properties = new PricingProperties();

    private PricingRuleEngine engine() {
        return new PricingRuleEngine(ruleMapper, properties);
    }

    @Test
    @DisplayName("两条规则按 priority 串联作用:1000 先 9 折再满 500 减 100 = 800")
    void rulesApplyInPriorityOrder() {
        given(ruleMapper.selectList(any())).willReturn(List.of(
                rule("MEMBER_DISCOUNT", "会员 9 折", "return price * 0.9;", 10, 1, null),
                rule("FULL_REDUCE_500_100", "满 500 减 100", "return price >= 500 ? price - 100 : price;", 20, 1, null)));

        PricingResult result = engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("800.00");
        assertThat(result.discount()).isEqualByComparingTo("200.00");
        assertThat(result.hits()).extracting(RuleHit::ruleCode)
                .containsExactly("MEMBER_DISCOUNT", "FULL_REDUCE_500_100");
        // 命中明细要能还原每一步的价格
        assertThat(result.hits().get(0).before()).isEqualByComparingTo("1000.00");
        assertThat(result.hits().get(0).after()).isEqualByComparingTo("900.00");
    }

    @Test
    @DisplayName("规则返回值高于原价:视为配错,忽略本条,继续跑后面的规则")
    void ruleThatRaisesPriceIsIgnored() {
        given(ruleMapper.selectList(any())).willReturn(List.of(
                rule("WRONG_SIGN", "写错符号", "return price + 100;", 10, 1, null),
                rule("MEMBER_DISCOUNT", "会员 9 折", "return price * 0.9;", 20, 1, null)));

        PricingResult result = engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("900.00");
        assertThat(result.hits()).extracting(RuleHit::ruleCode).containsExactly("MEMBER_DISCOUNT");
    }

    @Test
    @DisplayName("规则返回负数:按 0 处理,不会出现倒找钱的订单")
    void negativeResultClampsToZero() {
        given(ruleMapper.selectList(any())).willReturn(List.of(
                rule("OVER_REDUCE", "减过头", "return price - 99999;", 10, 1, null)));

        PricingResult result = engine().apply(new BigDecimal("299.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("0.00");
        assertThat(result.discount()).isEqualByComparingTo("299.00");
    }

    @Test
    @DisplayName("脚本语法错:跳过本条,不影响其余规则,也不抛异常给下单链路")
    void brokenScriptIsSkipped() {
        given(ruleMapper.selectList(any())).willReturn(List.of(
                rule("BROKEN", "语法错", "return price *;", 10, 1, null),
                rule("MEMBER_DISCOUNT", "会员 9 折", "return price * 0.9;", 20, 1, null)));

        PricingResult result = engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("900.00");
        assertThat(result.hits()).extracting(RuleHit::ruleCode).containsExactly("MEMBER_DISCOUNT");
    }

    @Test
    @DisplayName("返回非数字(布尔/字符串):跳过本条")
    void nonNumericResultIsSkipped() {
        given(ruleMapper.selectList(any())).willReturn(List.of(
                rule("BOOL", "返回布尔", "return true;", 10, 1, null),
                rule("TEXT", "返回文字", "return 'free';", 20, 1, null)));

        PricingResult result = engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("1000.00");
        assertThat(result.hits()).isEmpty();
    }

    @Test
    @DisplayName("规则未到生效时间:不参与计算")
    void notYetEffectiveRuleIsSkipped() {
        RuleEntity future = rule("FUTURE", "未生效", "return price * 0.5;", 10, 1, null);
        future.setStartTime(LocalDateTime.now().plusDays(1));
        given(ruleMapper.selectList(any())).willReturn(List.of(future));

        PricingResult result = engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("1000.00");
        assertThat(result.hits()).isEmpty();
    }

    @Test
    @DisplayName("门店级规则 scopeValue 不含本单门店:不参与计算")
    void storeScopedRuleOnlyAppliesToItsStore() {
        RuleEntity otherStore = rule("STORE_2", "二号门店活动", "return price - 50;", 10, 2, "2,3");
        given(ruleMapper.selectList(any())).willReturn(List.of(otherStore));

        // 下单门店是 1,规则只挂 2 和 3
        assertThat(engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L)).price())
                .isEqualByComparingTo("1000.00");
        // 门店 2 下单时生效
        assertThat(engine().apply(new BigDecimal("1000.00"), 2L, 46L, List.of(1L)).price())
                .isEqualByComparingTo("950.00");
    }

    @Test
    @DisplayName("总开关关闭:规则一条都不跑,金额原样返回")
    void disabledEngineSkipsAllRules() {
        properties.setEnabled(false);

        PricingResult result = engine().apply(new BigDecimal("1000.00"), 1L, 46L, List.of(1L));

        assertThat(result.price()).isEqualByComparingTo("1000.00");
        assertThat(result.hits()).isEmpty();
    }

    @Test
    @DisplayName("原价为 0 或空:直接返回,不查规则表")
    void zeroTotalSkipsRuleLoading() {
        assertThat(engine().apply(BigDecimal.ZERO, 1L, 46L, List.of(1L)).price())
                .isEqualByComparingTo("0");
        assertThat(engine().apply(null, 1L, 46L, List.of(1L)).price())
                .isEqualByComparingTo("0");
    }

    private static RuleEntity rule(String code, String name, String script, int priority, int scope, String scopeValue) {
        RuleEntity r = new RuleEntity();
        r.setId((long) code.hashCode());
        r.setRuleCode(code);
        r.setRuleName(name);
        r.setScript(script);
        r.setPriority(priority);
        r.setScope(scope);
        r.setScopeValue(scopeValue);
        r.setStatus(1);
        return r;
    }
}
