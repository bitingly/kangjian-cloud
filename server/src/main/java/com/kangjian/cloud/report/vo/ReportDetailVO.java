package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 报告详情 = 报告信息 + 检查项列表(报告文件是管理端上传的 PDF 原件,fileName 为 null 表示还没上传) */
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
    private String status;
    private Integer statusCode;

    @Schema(description = "报告文件名(管理端上传的 PDF 原始文件名;没上传时为 null)")
    private String fileName;

    private String generatedTime;

    @Schema(description = "检查项列表")
    private List<ReportItemVO> items;
}