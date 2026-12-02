package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.RuleEntity;
import com.kangjian.cloud.admin.mapper.RuleMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * domain = rule → mkt_rule(定价规则 / QLExpress 脚本,由 V16 重建)。
 * 前端列:id / ruleCode / ruleName / priority / scope / script / status / updatedAt
 *
 * <p>scope 前端只给「全局 / 门店」两个选项,表里是 1全局 2门店 3套餐;
 * 存量若有 3 会显示成「套餐」,不会被前端下拉框吞掉。
 * updatedAt 取 update_time(修改后回读一次库,所以它一定是新的)。
 */
@Component
@RequiredArgsConstructor
public class RuleAdminHandler extends AdminCrudHandler<RuleEntity> {

    /** mkt_rule.scope:1 全局 / 2 门店 / 3 套餐 */
    private static final Map<String, Integer> SCOPE = dict("全局", 1, "门店", 2, "套餐", 3);
    private static final Map<Integer, String> SCOPE_TEXT = invert(SCOPE);
    /** mkt_rule.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final RuleMapper ruleMapper;

    @Override
    public String domain() {
        return "rule";
    }

    @Override
    protected String label() {
        return "规则";
    }

    @Override
    protected BaseMapper<RuleEntity> mapper() {
        return ruleMapper;
    }

    @Override
    protected RuleEntity newEntity() {
        return new RuleEntity();
    }

    @Override
    protected Long idOf(RuleEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:规则编码 / 名称
        return List.of("rule_code", "rule_name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(RuleEntity entity) {
        entity.setPriority(100);
        entity.setScope(1);
        entity.setStatus(1);
    }

    @Override
    protected void applyOrder(QueryWrapper<RuleEntity> wrapper) {
        // 规则的执行顺序就是 priority 从小到大
        wrapper.orderByAsc("priority").orderByDesc("id");
    }

    @Override
    protected Map<String, Object> toVO(RuleEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("ruleCode", entity.getRuleCode());
        row.put("ruleName", entity.getRuleName());
        row.put("priority", entity.getPriority());
        row.put("scope", labelOf(SCOPE_TEXT, entity.getScope()));
        row.put("script", entity.getScript());
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        row.put("updatedAt", fmt(entity.getUpdateTime()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, RuleEntity entity) {
        String ruleCode = text(dto, "ruleCode");
        if (ruleCode != null) {
            if (!StringUtils.hasText(ruleCode)) {
                throw new BizException("规则编码不能为空");
            }
            entity.setRuleCode(ruleCode);
        }
        String ruleName = text(dto, "ruleName");
        if (ruleName != null) {
            if (!StringUtils.hasText(ruleName)) {
                throw new BizException("规则名称不能为空");
            }
            entity.setRuleName(ruleName);
        }
        Integer priority = intOf(dto, "priority");
        if (priority != null) {
            entity.setPriority(priority);
        }
        Integer scope = codeOf(SCOPE, text(dto, "scope"), "范围");
        if (scope != null) {
            entity.setScope(scope);
        }
        String script = text(dto, "script");
        if (script != null) {
            entity.setScript(script);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // scopeValue / startTime / endTime / remark 前端没有列 → 不收,保留原值
    }

    @Override
    protected void beforeInsert(RuleEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getRuleCode())) {
            throw new BizException("规则编码不能为空");
        }
        if (!StringUtils.hasText(entity.getRuleName())) {
            throw new BizException("规则名称不能为空");
        }
        if (!StringUtils.hasText(entity.getScript())) {
            throw new BizException("QLExpress 脚本不能为空");
        }
    }
}
