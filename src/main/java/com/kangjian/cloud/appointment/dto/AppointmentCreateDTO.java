package com.kangjian.cloud.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 约号请求。
 *
 * 收的东西:哪笔订单、哪天、哪个时段、体检人姓名、身份证号、手机号。
 * 不收 customerId(从 token 取)、storeId/packageId(从订单取)、scheduleId(后端查号源)。
 *
 * ★ 身份证只校验"非空 + 长度上限",不校验 18 位/校验位:
 *   真实体检中心还有护照、港澳台通行证、临时证件,卡死 18 位会把这些人挡在门外;
 *   防伪造靠到店"人证对照",不靠一个正则。落库只存脱敏值(见 AppointmentCreateService#maskIdCard)。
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

    @NotBlank(message = "请填写体检人姓名")
    @Size(max = 50, message = "姓名过长")
    @Schema(description = "体检人姓名", example = "张三")
    private String memberName;

    /** ★ 实名制:到店要用身份证核对"来的人就是预约的人",只有签到码挡不住冒用 */
    @NotBlank(message = "请填写体检人身份证号")
    @Size(max = 32, message = "身份证号过长")
    @Schema(description = "体检人身份证号(只存脱敏值,不校验校验位)", example = "110101199003071234")
    private String idCard;

    @NotBlank(message = "请填写体检人手机号")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    @Schema(description = "体检人手机号(门店核验/联系用)", example = "13800001234")
    private String phone;
}