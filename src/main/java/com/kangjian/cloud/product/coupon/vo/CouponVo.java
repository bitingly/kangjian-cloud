package com.kangjian.cloud.product.coupon.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 可用优惠券(结算页展示)。
 * ★ 只返回前端要用的字段:total/received/perLimit 是运营内部数据,不给前端
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "可用优惠券")
public class CouponVo {

    @Schema(description = "券 id(下单时回传 couponId)", example = "10")
    private Long id;

    @Schema(description = "券名称", example = "新人体检立减 50")
    private String name;

    @Schema(description = "1 满减 2 折扣", example = "1")
    private Integer type;

    @Schema(description = "使用门槛", example = "299.00")
    private BigDecimal threshold;

    @Schema(description = "满减金额", example = "50.00")
    private BigDecimal amount;

    @Schema(description = "折扣(仅 type=2 有意义)", example = "0.90")
    private BigDecimal discount;
}