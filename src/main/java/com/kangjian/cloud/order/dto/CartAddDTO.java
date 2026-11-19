package com.kangjian.cloud.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema
public class CartAddDTO {
    @NotNull(message = "套餐不能为空")
    private Long packageId;
    private Long storeId;
    private Integer quantity;

}