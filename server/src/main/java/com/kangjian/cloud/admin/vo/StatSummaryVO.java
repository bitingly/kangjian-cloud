package com.kangjian.cloud.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 单行汇总(笔数 + 金额)。
 * 由 AdminStatsMapper 的聚合 SQL 直接映射,不要在 Java 里再 stream 累加。
 */
@Data
public class StatSummaryVO {

    /** 笔数(COUNT(*)) */
    private Long cnt;

    /** 金额合计(SUM),无数据时 SQL 里 COALESCE 成 0,不会是 null */
    private BigDecimal amt;
}
