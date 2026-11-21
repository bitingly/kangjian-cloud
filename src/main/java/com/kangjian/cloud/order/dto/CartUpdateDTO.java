package com.kangjian.cloud.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 修改购物车项。两个字段都【可选】—— 前端只传要改的那个:
 *   updateCartItem(id, { quantity: 3 })
 *   updateCartItem(id, { selected: false })
 * ★ 前端字段名是 selected(boolean),不是数据库的 checked(1/0),Service 里转换。
 * ★ 不能有 customerId/id —— 归属从 token 取,行 id 从 URL 取。
 */
@Data
@Schema(description = "修改购物车项")
public class CartUpdateDTO {

    @Min(value = 1, message = "数量至少为 1")
    @Max(value = 10, message = "单次最多 10 份")
    @Schema(description = "数量(可选)", example = "3")
    private Integer quantity;

    @Schema(description = "是否勾选(可选)", example = "true")
    private Boolean selected;
}