package com.kangjian.cloud.admin.log;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志的列表项。
 *
 * <p>库里 business_type 是 0/1/2/3,status 是 0/1 —— 直接甩给前端的话,
 * 每个页面都要自己写一遍"0 是失败还是成功"的映射,写反了就会把失败操作
 * 显示成成功。所以在服务端就把中文算好,前端只负责展示。
 */
@Data
@Builder
@Schema(description = "操作日志")
public class OperLogVO {

    private Long id;

    @Schema(description = "模块标题", example = "套餐管理")
    private String title;

    @Schema(description = "操作类型", example = "修改")
    private String businessTypeText;

    @Schema(description = "原始类型码(0其他 1新增 2修改 3删除 4查询)")
    private Integer businessType;

    @Schema(description = "类名#方法名")
    private String method;

    private String requestMethod;

    private String requestUri;

    private Long operId;

    @Schema(description = "操作人姓名")
    private String operName;

    private String ip;

    @Schema(description = "请求参数(已脱敏)")
    private String params;

    @Schema(description = "结果", example = "成功")
    private String statusText;

    @Schema(description = "原始状态码(0失败 1成功)")
    private Integer status;

    private String errorMsg;

    @Schema(description = "耗时(毫秒)")
    private Integer costMs;

    private LocalDateTime createTime;

    public static OperLogVO of(OperLogEntity e) {
        return OperLogVO.builder()
                .id(e.getId())
                .title(e.getTitle())
                .businessType(e.getBusinessType())
                .businessTypeText(BusinessType.labelOf(e.getBusinessType()))
                .method(e.getMethod())
                .requestMethod(e.getRequestMethod())
                .requestUri(e.getRequestUri())
                .operId(e.getOperId())
                .operName(e.getOperName())
                .ip(e.getIp())
                .params(e.getParams())
                .status(e.getStatus())
                .statusText(Integer.valueOf(1).equals(e.getStatus()) ? "成功" : "失败")
                .errorMsg(e.getErrorMsg())
                .costMs(e.getCostMs())
                .createTime(e.getCreateTime())
                .build();
    }
}
