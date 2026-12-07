package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * C 端报告详情 = 报告信息 + 结构化检查项 + 结论。
 *
 * <p>报告只有一种形态:医生逐项录入、审核后生成的结构化结果。
 * 审核前 {@code items} 为空、{@code audited} 为 false —— 草稿不给客户看,
 * 页面按此显示"报告生成中"。PDF 原件已下线,不再有"只看原件"的分支。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "报告详情")
public class ReportDetailVO {

    private Long id;
    private String reportNo;
    private String packageName;
    private String customerName;
    private String examDate;

    @Schema(description = "状态文字:未开始 / 录入中 / 待审核 / 已审核")
    private String status;

    @Schema(description = "状态码 0未开始 1录入中 2待审核 3已审核")
    private Integer statusCode;

    private String generatedTime;

    @Schema(description = "总检结论")
    private String conclusion;

    @Schema(description = "健康建议")
    private String advice;

    @Schema(description = "主检医生")
    private String examDoctor;

    @Schema(description = "异常项数")
    private Integer abnormalCount;

    @Schema(description = "检查项总数")
    private Integer totalCount;

    @Schema(description = "是否已审核出报告(已审核才能导出 xlsx)")
    private Boolean audited;

    @Schema(description = "检查项明细;未审核时为空列表")
    private List<ReportItemVO> items;
}
