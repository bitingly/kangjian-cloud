package com.kangjian.cloud.report.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 提交一次录入。
 *
 * <p><b>定位键是 rowId(报告明细行主键),不是 itemId。</b>
 * 历史报告的 {@code item_id} 为空(改造前生成的报告没有这个列),
 * 按 itemId 定位会让这些报告一项都提交不上、已录入的结果在保存时丢失。
 * rowId 每行都有,且天然限定在本报告内 —— 前端也伪造不出别的报告的行。
 *
 * <p><b>只传结果,不传异常标记:</b> abnormalFlag 由 {@code ReportItemAnalyzer}
 * 按参考范围计算,前端传了也不认。
 *
 * <p>并发安全由体检记录的乐观锁({@code app_exam_record.version},V26)保证:
 * 后提交的请求版本过期 → 整单回滚并提示刷新。
 */
@Data
@Schema(description = "报告录入提交")
public class ReportFillDTO {

    @Schema(description = "检查项结果")
    @Valid
    @Size(max = 300, message = "一次提交的检查项不能超过 300 条")
    private List<ItemResult> items;

    @Data
    @Schema(description = "单项结果")
    public static class ItemResult {

        @Schema(description = "报告明细行 id(app_report_item.id)", requiredMode = Schema.RequiredMode.REQUIRED)
        private Long rowId;

        @Schema(description = "结果值;填空表示这一项还没做")
        private String resultValue;

        @Schema(description = "本项建议")
        private String doctorAdvice;
    }
}
