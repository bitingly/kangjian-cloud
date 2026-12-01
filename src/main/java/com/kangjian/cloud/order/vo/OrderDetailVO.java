package com.kangjian.cloud.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 订单详情(含明细列表) */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "订单详情")
public class OrderDetailVO {

    @Schema(description = "订单号")
    private String orderNo;

    @Schema(description = "状态文字", example = "待支付")
    private String status;

    @Schema(description = "状态码", example = "0")
    private Integer statusCode;

    @Schema(description = "下单时间")
    private LocalDateTime createTime;

    @Schema(description = "支付超时时间")
    private LocalDateTime expireTime;

    @Schema(description = "下单人")
    private String customerName;

    @Schema(description = "门店名")
    private String storeName;

    /** ★ 订单表不存日期/时段,值来自 app_appointment 里该订单最新一条未取消的预约单;没约号时为空 */
    @Schema(description = "预约日期(yyyy-MM-dd,未约号时为空)")
    private String appointmentDate;

    @Schema(description = "预约时段(未约号时为空)")
    private String appointmentSlot;

    /** ★ 前端用 order.amount 表示【应付】,商品合计 = amount + discount */
    @Schema(description = "应付金额", example = "997.00")
    private BigDecimal amount;

    @Schema(description = "优惠金额", example = "100.00")
    private BigDecimal discount;

    @Schema(description = "明细列表")
    private List<OrderItemVO> packageList;
}