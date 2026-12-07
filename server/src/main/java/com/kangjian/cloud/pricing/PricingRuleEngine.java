package com.kangjian.cloud.pricing;

import com.alibaba.qlexpress4.Express4Runner;
import com.alibaba.qlexpress4.InitOptions;
import com.alibaba.qlexpress4.QLOptions;
import com.alibaba.qlexpress4.QLResult;
import com.alibaba.qlexpress4.security.QLSecurityStrategy;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.admin.entity.RuleEntity;
import com.kangjian.cloud.pricing.mapper.PricingRuleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 定价规则引擎:把 mkt_rule 里的 QLExpress 脚本按优先级串成一条价格链。
 *
 * <p><b>脚本契约(和 V16 种子数据里那两条一致,不能改):</b>
 * <pre>
 *   入参  price(BigDecimal,当前金额) / storeId / customerId / packageIds(List&lt;Long&gt;)
 *   返回  折后金额(数字),整单优惠也可以直接 return 减完的价
 * </pre>
 * 例:`return price * 0.9;`、`return price >= 500 ? price - 100 : price;`。
 * 引擎把上一条的输出当作下一条的 price —— 所以 priority 就是"打几折再减多少"的顺序,
 * 顺序反了金额会差几十块,这也是 RuleAdminHandler 里按 priority 升序排的理由。
 *
 * <p><b>四个必须守住的边界(任何一条松了,下单链路都会被一条配错的规则打挂):</b>
 * <ol>
 *   <li><b>只降不升</b>:返回价高于入参价视为配错(或恶意脚本),本条作废,继续跑下一条。
 *       否则管理员写错一个符号就能把 299 的套餐卖成 2999。</li>
 *   <li><b>不为负</b>:返回负数按 0 处理,不会出现"倒找钱"的订单。</li>
 *   <li><b>异常即跳过</b>:语法错、除零、超时、返回非数字 —— 一律 log.warn 后跳过本条。
 *       规则是营销配置,配错不能变成"用户下不了单"。</li>
 *   <li><b>隔离 + 超时</b>:脚本只跑在 {@link QLSecurityStrategy#isolation()} 下(拿不到反射、
 *       拿不到 Class),每条限时 {@code kj.pricing.timeout-millis}。</li>
 * </ol>
 *
 * <p><b>线程安全</b>:{@link Express4Runner} 是长生命周期单例,内部有解析缓存;
 * 每次执行传入独立的 context Map 且 `polluteUserContext(false)`,脚本之间不会串变量。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PricingRuleEngine {

    /** 金额一律 2 位小数,四舍五入 —— 和库里的 DECIMAL(10,2) 对齐,避免 269.10000000000004 这类值进库 */
    private static final int MONEY_SCALE = 2;

    private final PricingRuleMapper ruleMapper;
    private final PricingProperties properties;

    /**
     * 引擎实例:隔离策略 + 不开 debug。
     *
     * <p>isolation 的含义是脚本里 `new File()`、`Runtime.getRuntime()`、`getClass()` 这类
     * 反射/类加载能力一律被拒 —— 脚本来源是管理端表单,不能给它等同后端的权限。
     */
    private final Express4Runner runner = new Express4Runner(
            InitOptions.builder()
                    .securityStrategy(QLSecurityStrategy.isolation())
                    .debug(false)
                    .build());

    /**
     * 对整单金额执行规则链。
     *
     * <p>不加事务:这是纯计算,读的是配置表,失败也不该回滚调用方已有的写入;
     * 调用方(下单)本身在事务里,这里跟着一起读即可。
     *
     * @param total      套餐原价合计
     * @param storeId    门店,用于筛选门店级规则
     * @param customerId 客户,透传给脚本(做会员价时要用)
     * @param packageIds 本单包含的套餐,用于筛选套餐级规则
     */
    public PricingResult apply(BigDecimal total, Long storeId, Long customerId, List<Long> packageIds) {
        if (total == null || total.signum() <= 0) {
            return PricingResult.none(total);
        }
        if (!properties.isEnabled()) {
            return PricingResult.none(total);
        }

        List<RuleEntity> rules = loadRules();
        if (rules.isEmpty()) {
            return PricingResult.none(total);
        }

        Set<Long> pkgIds = packageIds == null ? Set.of() : packageIds.stream()
                .filter(Objects::nonNull).collect(Collectors.toSet());

        BigDecimal price = total;
        List<RuleHit> hits = new ArrayList<>();
        for (RuleEntity rule : rules) {
            if (!appliesTo(rule, storeId, pkgIds)) {
                continue;
            }
            BigDecimal before = price;
            BigDecimal after = runOne(rule, before, storeId, customerId, packageIds);
            if (after == null) {
                continue;
            }
            if (after.compareTo(before) > 0) {
                // 只降不升:配错的规则作废,不影响后面继续算
                log.warn("[定价] 规则试图加价,已忽略 rule={} before={} after={}",
                        rule.getRuleCode(), before, after);
                continue;
            }
            price = after;
            hits.add(new RuleHit(rule.getRuleCode(), rule.getRuleName(), before, after));
        }

        BigDecimal discount = total.subtract(price);
        if (!hits.isEmpty()) {
            log.info("[定价] 规则链 原价={} 实算={} 优惠={} 命中={}",
                    total, price, discount,
                    hits.stream().map(RuleHit::ruleCode).toList());
        }
        return new PricingResult(price, discount, hits);
    }

    /* ==================== 读规则 ==================== */

    /**
     * 取启用中的规则,按 priority 升序。
     *
     * <p>status / deleted 交给 SQL(deleted 由 @TableLogic 自动拼),
     * 生效时间与作用范围在 Java 里判 —— 前者是时间比较,后者要解析 scopeValue 的 id 列表,
     * 都不适合写进每次下单都要走的 SQL 里。
     */
    private List<RuleEntity> loadRules() {
        int limit = Math.max(1, properties.getMaxRules());
        List<RuleEntity> rules = ruleMapper.selectList(new LambdaQueryWrapper<RuleEntity>()
                .eq(RuleEntity::getStatus, 1)
                .orderByAsc(RuleEntity::getPriority)
                .orderByAsc(RuleEntity::getId)
                .last("limit " + limit));
        return rules == null ? List.of() : rules;
    }

    /**
     * 规则是否作用于本单。
     * <p>scope:1 全局 / 2 门店 / 3 套餐。scopeValue 存的是逗号分隔的 id 列表(单个 id 也兼容)。
     * 套餐级规则的口径是"本单包含其中任一"——整单只有一条价格链,不做按套餐分别定价。
     * 时间窗口为空表示不限;scopeValue 为空的门店/套餐级规则视为未配置完成,不参与。
     */
    private boolean appliesTo(RuleEntity rule, Long storeId, Set<Long> packageIds) {
        LocalDateTime now = LocalDateTime.now();
        if (rule.getStartTime() != null && now.isBefore(rule.getStartTime())) {
            return false;
        }
        if (rule.getEndTime() != null && now.isAfter(rule.getEndTime())) {
            return false;
        }
        int scope = rule.getScope() == null ? 1 : rule.getScope();
        if (scope == 1) {
            return true;
        }
        List<Long> ids = parseIds(rule.getScopeValue());
        if (ids.isEmpty()) {
            log.warn("[定价] 规则 scope={} 但 scopeValue 为空或非法,跳过 rule={}", scope, rule.getRuleCode());
            return false;
        }
        if (scope == 2) {
            return storeId != null && ids.contains(storeId);
        }
        return packageIds != null && packageIds.stream().anyMatch(ids::contains);
    }

    private static List<Long> parseIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return Long.parseLong(s);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .toList();
    }

    /* ==================== 跑一条 ==================== */

    /**
     * 执行单条脚本,任何异常都吞掉并返回 null(调用方据此跳过本条)。
     *
     * <p>context 每次新建:QLExpress 会把脚本里赋值的变量写回 context,
     * 复用同一个 Map 就等于上一条规则的中间变量泄漏给下一条。
     */
    private BigDecimal runOne(RuleEntity rule, BigDecimal price, Long storeId,
                              Long customerId, List<Long> packageIds) {
        String script = rule.getScript();
        if (script == null || script.isBlank()) {
            log.warn("[定价] 规则没有脚本,跳过 rule={}", rule.getRuleCode());
            return null;
        }

        Map<String, Object> context = new LinkedHashMap<>(4);
        context.put("price", price);
        context.put("storeId", storeId);
        context.put("customerId", customerId);
        context.put("packageIds", packageIds == null ? List.of() : packageIds);

        QLOptions options = QLOptions.builder()
                .timeoutMillis(properties.getTimeoutMillis())
                .cache(true)                 // 同一脚本文本只解析一次
                .polluteUserContext(false)   // 脚本写变量不污染入参
                .avoidNullPointer(true)      // 缺属性时返回 null 而不是 NPE,交给下面的类型判断
                .build();

        Object raw;
        try {
            QLResult result = runner.execute(script, context, options);
            raw = result == null ? null : result.getResult();
        } catch (RuntimeException e) {
            // QLExpress 的异常体系(QLEXception / QLTimeoutException)都继承 RuntimeException,
            // 语法错、超时、被隔离策略拒绝都从这里出来 —— 一条配错的规则不能让下单 500
            log.warn("[定价] 规则执行失败,已跳过 rule={} cause={}", rule.getRuleCode(), e.toString());
            return null;
        }

        BigDecimal after = toMoney(raw);
        if (after == null) {
            log.warn("[定价] 规则返回值不是数字,已跳过 rule={} raw={}", rule.getRuleCode(), raw);
            return null;
        }
        if (after.signum() < 0) {
            log.warn("[定价] 规则返回负数,按 0 处理 rule={} raw={}", rule.getRuleCode(), raw);
            return BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        }
        return after;
    }

    /**
     * 脚本返回值 → 金额。
     * <p>BigDecimal / 各种 Number 都接受(String 形式的数字也认,规则里引号包一层的情况很常见);
     * 其余类型(布尔、List、对象)一律视为无效 —— 返回 true 被当成 1 元是最难查的那种事故。
     */
    private static BigDecimal toMoney(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof BigDecimal bd) {
            return bd.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        }
        if (raw instanceof Number number) {
            return new BigDecimal(number.toString()).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return new BigDecimal(s.trim()).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
