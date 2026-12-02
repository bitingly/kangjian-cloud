package com.kangjian.cloud.product.schedule.vo;


import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 号源时段(给结算页选时段用) */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "号源时段")
public class ScheduleVo {

    @Schema(description = "排期 id(前端选中后回传下单 slotId)", example = "382")
    private Long id;

    @Schema(description = "时段,如 07:30-08:30", example = "07:30-08:30")
    private String timeSlot;

    @Schema(description = "容量", example = "10")
    private Integer capacity;

    @Schema(description = "已约", example = "6")
    private Integer booked;

    @Schema(description = "剩余 = capacity - booked(可能为 0)", example = "4")
    private Integer remaining;
}