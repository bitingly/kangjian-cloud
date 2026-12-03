package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 报告详情 = 报告基本信息 + 报告文件。
 * <p>
 * 报告内容一律以管理端上传的 PDF 原件为准,系统不再生成/返回检查项结果;
 * items 字段保留(恒为空列表)只为兼容历史前端,不要再用它渲染任何明细或结论。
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
    private String status;
    private Integer statusCode;

    @Schema(description = "报告文件名(管理端上传的 PDF 原始文件名;没上传时为 null)")
    private String fileName;

    private String generatedTime;

    @Schema(description = "已停用:恒为空列表,报告明细已改由管理端上传的 PDF 原件承载")
    private List<ReportItemVO> items;
}