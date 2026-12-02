package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 报告检查项(前端列:name / result / abnormal / suggestion) */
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