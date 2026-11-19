package com.kangjian.cloud.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 购物车项(VO —— 字段对齐前端 Cart.vue / store/cart.js)。
 * ★ 不含 storeName:门店在结算页选,购物车不展示(前端表格没有门店列)。
 * ★ 不含 customerId:内部字段,不返回给前端。
 * ★ 不含 amount:前端自己算 price * quantity,后端给了反而两份真相。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "购物车项")
public class CartVO {

    @Schema(description = "购物车项 id(勾选/改数量/删除都用它)", example = "1")
    private Long id;

    @Schema(description = "套餐 id(结算时传给下单接口)", example = "1")
    private Long packageId;

    @Schema(description = "套餐名", example = "入职体检套餐 A")
    private String name;

    @Schema(description = "封面:前端当文本渲染,给套餐名首字", example = "入")
    private String cover;

    @Schema(description = "实时单价(套餐改价这里跟着变)", example = "299.00")
    private BigDecimal price;

    @Schema(description = "数量", example = "2")
    private Integer quantity;

    @Schema(description = "是否勾选(数据库 checked 1/0 转成 true/false)", example = "true")
    private Boolean selected;

    @Schema(description = "门店 id(0 = 待定;真实门店在结算页选)", example = "0")
    private Long storeId;

    @Schema(description = "套餐是否还在售", example = "true")
    private Boolean available;
}