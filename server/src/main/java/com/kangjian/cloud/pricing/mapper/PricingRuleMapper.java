package com.kangjian.cloud.pricing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.RuleEntity;

/**
 * mkt_rule 的只读入口(定价引擎用)。
 *
 * <p>管理端增删改查走 {@code admin.mapper.RuleMapper},这里只负责下单时的读取。
 * 两个 Mapper 指向同一张表是这个项目里唯一的重叠:分开是为了让 pricing 包不反向依赖 admin 包 ——
 * {@code admin} 是"后台可编辑"的边界,{@code pricing} 是"前台执行"的边界,
 * 让执行侧依赖编辑侧的实体,迟早会把后台 DTO 泄漏进下单链路。
 *
 * <p>包名必须以 .mapper 结尾:@MapperScan 扫的是 {@code com.kangjian.cloud.**.mapper}。
 */
public interface PricingRuleMapper extends BaseMapper<RuleEntity> {
}
