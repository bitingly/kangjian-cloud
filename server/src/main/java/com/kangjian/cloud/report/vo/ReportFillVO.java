package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * MIS 端「体检结果录入」页的完整数据:报告头 + 按检查组分层的结果清单。
 *
 * <p>清单以<b>套餐当前配置</b>为准,不是以库里已存的结果为准 ——
 * 医生打开页面时要看到"这个套餐一共该查哪些项",哪怕一项都还没填。
 * 已填的结果作为值合并进来(见 {@link ReportFillItemVO#getResultValue()}),
 * 没填的项 {@code resultValue} 为 null,前端显示空输入框。
 */
@Data
@Builder
@Schema(description = "报告录入数据")
public class ReportFillVO {

    private Long id;

    private String reportNo;

    @Schema(description = "体检人")
    private String memberName;

    @Schema(description = "身份证掩码")
    private String idCardMask;

    private String packageName;

    private String storeName;

    @Schema(description = "体检日期", example = "2026-12-07")
    private String examDate;

    @Schema(description = "预约单号")
    private String apptNo;

    @Schema(description = "录入进度:0未开始 1录入中 2待审核 3已审核")
    private Integer examStatus;

    @Schema(description = "录入进度中文", example = "待审核")
    private String examStatusText;

    @Schema(description = "已填项数")
    private Integer filledCount;

    @Schema(description = "检查项总数")
    private Integer totalCount;

    @Schema(description = "异常项数")
    private Integer abnormalCount;

    @Schema(description = "总检结论")
    private String conclusion;

    @Schema(description = "健康建议")
    private String advice;

    @Schema(description = "主检医生")
    private String examDoctor;

    @Schema(description = "是否已审核(已审核后录入内容锁定)")
    private Boolean audited;

    @Schema(description = "按检查组分组的结果")
    private List<ReportFillGroupVO> groups;
}
