package com.kangjian.cloud.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
public class OrderVO {
    @Schema(description = "订单号", example = "KJ20261127123456789")
    private String orderNo;
    @Schema(description = "订单总金额")
    private BigDecimal totalAmount;
    @Schema(description = "订单优惠金额")
    private BigDecimal discountAmount;
    @Schema(description = "订单支付金额")
    private BigDecimal payAmount;
    @Schema(description = "订单状态")
    private Integer status;
    @Schema(description = "订单过期时间")
    private LocalDateTime expireTime;
    @Schema(description = "订单创建时间")
    private LocalDateTime createTime;

}
