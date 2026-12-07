package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * 报告列表项。
 * 字段名对齐前端:packageName / customerName / examDate / status(中文)。
 *
 * <p>状态只有一个来源:体检记录的录入 / 审核进度(未开始 / 录入中 / 待审核 / 已审核)。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "体检报告")
public class ReportVO {

    @Schema(description = "报告 id")
    private Long id;

    @Schema(description = "报告编号")
    private String reportNo;

    @Schema(description = "套餐名", example = "入职体检套餐 A")
    private String packageName;

    @Schema(description = "体检人", example = "张三")
    private String customerName;

    @Schema(description = "体检日期", example = "2026-11-30")
    private LocalDate examDate;

    @Schema(description = "状态文字:未开始 / 录入中 / 待审核 / 已审核", example = "已审核")
    private String status;

    @Schema(description = "状态码 0未开始 1录入中 2待审核 3已审核", example = "3")
    private Integer statusCode;

    @Schema(description = "异常项数(未审核时为 0)")
    private Integer abnormalCount;

    @Schema(description = "报告建单时间")
    private String generatedTime;
}
