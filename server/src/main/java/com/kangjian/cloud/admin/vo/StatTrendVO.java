package com.kangjian.cloud.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 趋势项(按天 / 按月聚合共用)。
 * label 是已经格式化好的展示值(如 12-06 或 2026-12),补零由上层按日期序列填。
 */
@Data
public class StatTrendVO {

    private String label;

    /** 笔数(按月趋势时也会填,便于前端做量价对比) */
    private Long cnt;

    /** 金额合计 */
    private BigDecimal amt;
}
