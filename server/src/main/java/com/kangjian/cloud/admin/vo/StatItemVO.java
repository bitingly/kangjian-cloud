package com.kangjian.cloud.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 排行榜单项(按名称聚合):套餐销量、门店销量共用。
 */
@Data
public class StatItemVO {

    /** 聚合维度名称(套餐名快照) */
    private String name;

    /** 笔数 */
    private Long cnt;

    /** 金额合计 */
    private BigDecimal amt;
}
