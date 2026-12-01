package com.kangjian.cloud.appointment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约单展示对象(前端"我的预约"/"预约详情"/约号成功弹窗共用)。
 *
 * ★ 字段名对齐前端:
 *     checkinCode  → 前端弹窗里的"签到码:xxxxxx"(表里没有,取预约单号后 6 位)
 *     status       → 数字状态码(0待体检/1已完成/2已取消/3已改约),给需要判断/样式的地方
 *     statusText   → 状态中文文字(前端标签/筛选读的是这个)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "预约单")
public class AppointmentVO {

    @Schema(description = "预约单 id")
    private Long id;

    @Schema(description = "预约单号", example = "AP20261128103012001")
    private String apptNo;

    /** ★ 签到码:预约单号后 6 位(表里没有这个字段) */
    @Schema(description = "签到码", example = "12001")
    private String checkinCode;

    @Schema(description = "来源订单号", example = "KJ20261127123456789")
    private String orderNo;

    @Schema(description = "体检日期", example = "2026-11-28")
    private LocalDate examDate;

    @Schema(description = "时段", example = "07:30-08:30")
    private String timeSlot;

    @Schema(description = "门店名", example = "美年大健康·中心店")
    private String storeName;

    @Schema(description = "套餐名", example = "入职体检套餐 A")
    private String packageName;

    @Schema(description = "套餐 id(改约时查号源用)")
    private Long packageId;

    @Schema(description = "门店 id(改约时查号源用)")
    private Long storeId;

    @Schema(description = "体检人", example = "张三")
    private String memberName;
    @Schema(description = "体检人手机号(脱敏)", example = "138****1234")
    private String memberPhone;

    /** ★ 只返回脱敏值(库里也只有脱敏值),给前台/前端做"人证对照" */
    @Schema(description = "体检人身份证(脱敏)", example = "110********1234")
    private String memberIdCard;

    @Schema(description = "状态码 0待体检 1已完成 2已取消 3已改约", example = "0")
    private Integer status;

    @Schema(description = "状态文字", example = "待体检")
    private String statusText;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "是否已到店签到")
    private Boolean checkedIn;

    @Schema(description = "排队号(签到后才有)", example = "A012")
    private String queueNo;
}
