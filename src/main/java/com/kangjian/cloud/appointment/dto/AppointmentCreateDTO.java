package com.kangjian.cloud.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 约号请求(实名制)。
 *
 * ★ 体检中心的硬要求:预约必须提供【体检人真实姓名 + 身份证号 + 手机号】
 *   否则到店无法核验身份,只能算"无名预约"
 * ★ 只收用户的选择:哪笔订单、哪天、哪个时段、体检人是谁
 */
@Data
@Schema(description = "约号请求")
public class AppointmentCreateDTO {

    @NotBlank(message = "订单号不能为空")
    @Schema(description = "订单号", example = "KJ20261127123456789")
    private String orderNo;

    @NotBlank(message = "请选择体检日期")
    @Schema(description = "体检日期", example = "2026-12-03")
    private String date;

    @NotBlank(message = "请选择体检时段")
    @Schema(description = "时段(必须和号源接口返回的一致)", example = "07:30-08:30")
    private String timeSlot;

    /** 体检人真实姓名(实名制,必填) */
    @NotBlank(message = "请填写体检人姓名")
    @Size(max = 50, message = "姓名过长")
    @Schema(description = "体检人姓名", example = "张三")
    private String memberName;

    /** 体检人身份证(18 位,后端校验校验位;只存脱敏值,不存明文) */
    @NotBlank(message = "请填写体检人身份证号")
    @Pattern(regexp = "^\\d{17}[\\dXx]$", message = "身份证号格式不正确")
    @Schema(description = "体检人身份证号", example = "130102200305121234")
    private String idCard;

    /** 体检人手机号(门店核验/联系用) */
    @NotBlank(message = "请填写体检人手机号")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    @Schema(description = "体检人手机号", example = "13800001234")
    private String phone;
}