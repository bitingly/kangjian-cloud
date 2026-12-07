package com.kangjian.cloud.report.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 审核出报告。
 *
 * <p>审核是这份报告的生命周期终点:审核之后录入内容锁定,再改就必须走
 * 撤回流程(本项目没做撤回,已审核的报告只能重新生成一份新的,
 * 因为历史报告要能原样留档)。
 */
@Data
@Schema(description = "报告审核")
public class ReportAuditDTO {

    @Schema(description = "总检结论", example = "本次体检未见明显异常,建议 1 年后复查")
    @Size(max = 1000, message = "总检结论不能超过 1000 字")
    private String conclusion;

    @Schema(description = "健康建议")
    @Size(max = 1000, message = "健康建议不能超过 1000 字")
    private String advice;

    @Schema(description = "主检医生姓名(打印在报告上)", example = "王医生")
    @Size(max = 50, message = "医生姓名不能超过 50 字")
    private String examDoctor;
}
