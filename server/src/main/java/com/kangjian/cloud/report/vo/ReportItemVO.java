package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 报告检查项(C 端详情页按检查组展示)。
 *
 * <p>异常与否直接来自库里算好的 {@code abnormal_flag},不在前端二次判断 ——
 * 前端拿字符串比区间,遇到 "4.0-10.0" 与 "90-140/60-90" 两种写法就会判错。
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

    @Schema(description = "结果值", example = "11.2")
    private String result;

    @Schema(description = "单位", example = "×10⁹/L")
    private String unit;

    @Schema(description = "参考范围", example = "4.0-10.0")
    private String refRange;

    @Schema(description = "是否异常(偏高/偏低/阳性都算)")
    private Boolean abnormal;

    @Schema(description = "异常提示(偏高/偏低/阳性);正常时为空串")
    private String abnormalText;

    @Schema(description = "医生建议")
    private String suggestion;
}
