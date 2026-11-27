package com.kangjian.cloud.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 约号请求。
 * 前端 OrderList 的"去约号"弹窗发的是 { orderNo, date, timeSlot }。
 *
 * ★ 只收【用户的选择】:哪笔订单、哪天、哪个时段、可能还有体检人姓名
 * ★ 不收:customerId(从 token 取)、storeId/packageId(从订单取)、scheduleId(后端查号源)
 */
@Data
@Schema(description = "约号请求")
public class AppointmentCreateDTO {

    @NotBlank(message = "订单号不能为空")
    @Schema(description = "订单号", example = "KJ20261127123456789")
    private String orderNo;

    /**
     * 体检日期字符串 yyyy-MM-dd。
     * ★ 收 String 而不是 LocalDate:格式错了能返回"日期格式不正确"这种人话,
     *   比 Spring 的类型转换异常友好
     */
    @NotBlank(message = "请选择体检日期")
    @Schema(description = "体检日期", example = "2026-11-28")
    private String date;

    /**
     * 时段文本,必须和号源接口返回的 time_slot【完全一致】(包括空格),
     * 否则查不到号源。
     */
    @NotBlank(message = "请选择体检时段")
    @Schema(description = "时段", example = "07:30-08:30")
    private String timeSlot;

    /** 体检人姓名:不传 = 本人(用客户昵称/真名兜底) */
    @Size(max = 50, message = "体检人姓名过长")
    @Schema(description = "体检人姓名(可选)", example = "张三")
    private String memberName;
}