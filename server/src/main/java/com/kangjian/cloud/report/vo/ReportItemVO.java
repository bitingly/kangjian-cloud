package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 报告检查项。
 * <p>
 * 已停用:报告内容以管理端上传的 PDF 原件为准,系统不再生成检查项结果,
 * 本 VO 仅作为 {@link ReportDetailVO} 里 items 字段的类型保留(该字段恒为空列表)。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "报告检查项")
public class ReportItemVO {

    @Schema(description = "检查组", example = "血常规")
    private String groupName;

    @Schema(description = "检查项", example = "白细胞计数")
    private String name;

    @Schema(description = "结果", example = "11.2 ×10⁹/L(参考 4.0-10.0)")
    private String result;

    @Schema(description = "是否异常(偏高/偏低/阳性都算)")
    private Boolean abnormal;

    @Schema(description = "建议")
    private String suggestion;
}