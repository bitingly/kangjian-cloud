package com.kangjian.cloud.report.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 一个检查组(血常规 / 肝功能…)及其下所有检查项。
 *
 * <p>按组分而不是平铺:医生录入是按科室走的(先抽血、再内科),
 * 平铺三十多项既看不出进度也容易漏项。
 */
@Data
@Builder
@Schema(description = "检查组及其检查项")
public class ReportFillGroupVO {

    private Long groupId;

    @Schema(description = "检查组名称", example = "血常规")
    private String groupName;

    @Schema(description = "本组项数")
    private Integer itemCount;

    @Schema(description = "本组已填项数")
    private Integer filledCount;

    private List<ReportFillItemVO> items;
}
