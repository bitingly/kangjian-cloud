package com.kangjian.cloud.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 门店销售排行项。
 * 门店名不在这里解析:SQL 只返回 store_id,名称由 AdminStatsService 用门店表兜底,
 * 避免把"门店" + id 这种展示文案写进 SQL。
 */
@Data
public class StatStoreVO {

    private Long storeId;

    /** 笔数 */
    private Long cnt;

    /** 金额合计 */
    private BigDecimal amt;
}
