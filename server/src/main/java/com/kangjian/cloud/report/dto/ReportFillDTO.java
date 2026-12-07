package com.kangjian.cloud.report.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 提交一次录入(全量覆盖)。
 *
 * <p><b>为什么是"全量"而不是"增量":</b> 医生是一屏一屏改的,
 * 增量接口要先算出"哪些项被删了";全量提交简单且可重放(网络重试不会产生重复项)。
 * 后端在同一事务里先删该报告的所有明细再插入。并发安全由体检记录的乐观锁
 * （{@code app_exam_record.version}，V26）保证:后提交的请求版本过期 → 整单回滚并提示刷新。
 * 注意 {@code uk_report_item} 只保证"一份报告里同一项目只有一行",它挡不住并发覆盖。
 *
 * <p><b>只传结果,不传异常标记:</b> abnormalFlag 由 {@code ReportItemAnalyzer}
 * 按参考范围计算,前端传了也不认。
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

        @Schema(description = "pms_item.id", requiredMode = Schema.RequiredMode.REQUIRED)
        private Long itemId;

        @Schema(description = "结果值;填空表示这一项还没做")
        private String resultValue;

        @Schema(description = "本项建议")
        private String doctorAdvice;
    }
}
