package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 单个检查项的录入状态。
 *
 * <p>{@code abnormalFlag} 是<b>后端算出来的</b>,前端只负责展示 ——
 * 录入接口不接收这个字段。原因:医生把 11.2 填进"4.0-10.0"这一项时,
 * 异常与否是客观结论,不能让前端传一个"正常"过来就能改掉。
 */
@Data
@Builder
@Schema(description = "检查项录入状态")
public class ReportFillItemVO {

    @Schema(description = "报告明细行 id(app_report_item.id),保存时回传 —— 唯一可靠的定位键")
    private Long rowId;

    @Schema(description = "pms_item.id;历史数据为空,不要用它定位", example = "12")
    private Long itemId;

    private String itemName;

    private String unit;

    @Schema(description = "参考范围", example = "4.0-10.0")
    private String refRange;

    @Schema(description = "1数值 2阴阳性 3文本 4图片")
    private Integer resultType;

    @Schema(description = "已填结果;未填时为 null")
    private String resultValue;

    @Schema(description = "0正常 1偏高 2偏低 3阳性")
    private Integer abnormalFlag;

    @Schema(description = "异常中文(偏高/偏低/阳性),正常时为空串")
    private String abnormalText;

    @Schema(description = "医生建议")
    private String doctorAdvice;
}
