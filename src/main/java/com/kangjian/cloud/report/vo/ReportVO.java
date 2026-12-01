package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * 报告展示对象(列表与详情共用)。
 * 字段名对齐前端:packageName / customerName / examDate / status(中文)/ fileName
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

    @Schema(description = "状态文字(前端判断是否可下载)", example = "已生成")
    private String status;

    @Schema(description = "状态码 0待生成 1生成中 2成功 3失败", example = "2")
    private Integer statusCode;

    @Schema(description = "下载文件名")
    private String fileName;

    @Schema(description = "生成时间")
    private String generatedTime;
}