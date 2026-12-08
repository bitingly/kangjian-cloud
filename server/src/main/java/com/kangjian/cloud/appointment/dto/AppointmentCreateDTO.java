package com.kangjian.cloud.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 约号请求。
 *
 * 收的东西:哪笔订单、哪天、哪个时段、体检人姓名、手机号,身份证选填。
 * 不收 customerId(从 token 取)、storeId/packageId(从订单取)、scheduleId(后端查号源)。
 *
 * 身份证已改为选填:约号页不再要求填写,传了也只落脱敏值(见 AppointmentCreateService#maskIdCard),不传则为 NULL。
 */
@Data
@Schema(description = "约号请求")
public class AppointmentCreateDTO {

    @NotBlank(message = "订单号不能为空")
    @Schema(description = "订单号", example = "KJ20261127123456789")
    private String orderNo;

    /**
     * 要约的【订单明细】id。
     *
     * <p>一单多套餐时每条明细要各自约一次(一条明细 = 一个人次),所以约号必须指明是哪条明细。
     * <p>可空:不传时后端自动挑「该订单下还没有有效预约的第一条明细」,
     * 单套餐订单(绝大多数)因此完全不用改前端。
     */
    @Schema(description = "订单明细 id(选填;不传则自动选第一条未约的明细)", example = "9008")
    private Long orderItemId;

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

    /** 选填:前端约号不再收集身份证,传了也只存脱敏值,不传就落 NULL */
    @Size(max = 32, message = "身份证号过长")
    @Schema(description = "体检人身份证号(选填,只存脱敏值)", example = "110101199003071234")
    private String idCard;

    @NotBlank(message = "请填写体检人手机号")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    @Schema(description = "体检人手机号(门店核验/联系用)", example = "13800001234")
    private String phone;
}