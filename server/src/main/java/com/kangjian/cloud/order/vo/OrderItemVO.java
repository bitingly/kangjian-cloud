package com.kangjian.cloud.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 订单明细(给前端展示)。
 * 字段名要和前端对齐:数据库的 package_name/sub_price → 前端用 name/price
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "订单明细")
public class OrderItemVO {

    @Schema(description = "订单明细 id(约号时指明约的是哪一条明细)", example = "9008")
    private Long orderItemId;

    @Schema(description = "套餐 id", example = "1")
    private Long packageId;

    @Schema(description = "套餐名(下单时的快照)", example = "入职体检套餐 A")
    private String name;

    @Schema(description = "单价(下单时的快照)", example = "299.00")
    private BigDecimal price;

    @Schema(description = "数量", example = "2")
    private Integer quantity;

    @Schema(description = "小计", example = "598.00")
    private BigDecimal amount;
}