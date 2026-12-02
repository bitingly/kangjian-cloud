package com.kangjian.cloud.product.schedule.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 某一天的号源摘要(结算页 14 天号源条用) */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "日期号源摘要")
public class ScheduleDateVo {

    @Schema(description = "日期 yyyy-MM-dd", example = "2026-11-21")
    private String date;

    @Schema(description = "当天是否还有号", example = "true")
    private Boolean available;

    @Schema(description = "当天剩余号数(所有时段合计)", example = "27")
    private Integer remaining;
}