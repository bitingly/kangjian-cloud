package com.kangjian.cloud.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 取消订单(原因可空) */
@Data
@Schema(description = "取消订单")
public class OrderCancelDTO {

    @Size(max = 255, message = "取消原因过长")
    @Schema(description = "取消原因", example = "行程有变")
    private String reason;
}