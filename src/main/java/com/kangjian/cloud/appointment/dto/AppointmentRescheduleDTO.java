package com.kangjian.cloud.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 改约(换日期/时段) */
@Data
@Schema(description = "改约")
public class AppointmentRescheduleDTO {

    @NotBlank(message = "请选择新的体检日期")
    @Schema(description = "新日期", example = "2026-12-08")
    private String date;

    @NotBlank(message = "请选择新的体检时段")
    @Schema(description = "新时段", example = "08:30-09:30")
    private String timeSlot;
}