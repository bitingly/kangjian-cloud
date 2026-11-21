package com.kangjian.cloud.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema
public class CartAddDTO {
    @NotNull(message = "套餐不能为空")
    @Schema(description = "套餐 id", example = "1")
    private Long packageId;
    private Long storeId;
    @Min(value = 1, message = "数量至少为 1")
    @Max(value = 10, message = "数量最多 10 份")
    @Schema(description = "数量", example = "2")
    private Integer quantity;

}