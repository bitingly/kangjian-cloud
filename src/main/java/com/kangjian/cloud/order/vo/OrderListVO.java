package com.kangjian.cloud.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 我的订单(列表项)。
 * ★ status 给【中文】—— 前端是拿 row.status === '待支付' 判断的
 * ★ statusCode 给数字,方便以后做筛选/统计
 * ★ packageList 前端列表里要显示"套餐(×数量)"这一列
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "订单列表项")
public class OrderListVO {

    @Schema(description = "订单号", example = "KJ20261123162052104")
    private String orderNo;

    @Schema(description = "状态文字", example = "待支付")
    private String status;

    @Schema(description = "状态码 0待支付 1已支付 2已预约 3已完成 4已取消 5退款中", example = "0")
    private Integer statusCode;

    @Schema(description = "下单时间", example = "2026-11-23T16:20:52")
    private LocalDateTime createTime;

    @Schema(description = "应付金额", example = "997.00")
    private BigDecimal amount;

    @Schema(description = "门店 id(约号时要按门店查号源)", example = "1")
    private Long storeId;

    @Schema(description = "门店名", example = "美年大健康中心店")
    private String storeName;

    @Schema(description = "套餐明细(列表页展示用)")
    private List<OrderItemVO> packageList;
}