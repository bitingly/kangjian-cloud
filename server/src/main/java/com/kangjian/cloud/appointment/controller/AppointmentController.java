package com.kangjian.cloud.appointment.controller;

import com.kangjian.cloud.appointment.dto.AppointmentCreateDTO;
import com.kangjian.cloud.appointment.dto.AppointmentRescheduleDTO;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.service.CheckinService;
import com.kangjian.cloud.appointment.service.AppointmentCancelService;
import com.kangjian.cloud.appointment.service.AppointmentCreateService;
import com.kangjian.cloud.appointment.service.AppointmentQueryService;
import com.kangjian.cloud.appointment.service.AppointmentRescheduleService;
import com.kangjian.cloud.appointment.vo.AppointmentVO;
import com.kangjian.cloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** C 端体检预约(需要登录) */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-预约")
public class AppointmentController {

    private final AppointmentCreateService appointmentCreateService;
    private final AppointmentQueryService appointmentQueryService;
    private final AppointmentRescheduleService appointmentRescheduleService;
    private final CheckinService checkinService;
    private final AppointmentCancelService appointmentCancelService;

    /** 约号:已支付订单 + 选日期时段 → 扣号源 + 生成预约单 */
    @Operation(summary = "约号")
    @PostMapping("/appointments")
    public R<AppointmentVO> create(@Valid @RequestBody AppointmentCreateDTO dto) {
        return R.ok(appointmentCreateService.create(dto));
    }

    /** 我的预约列表 */
    @Operation(summary = "我的预约")
    @GetMapping("/appointments")
    public R<List<AppointmentVO>> list(@RequestParam(required = false) String status) {
        return R.ok(appointmentQueryService.list(status));
    }

    /** 预约详情 */
    @Operation(summary = "预约详情")
    @GetMapping("/appointments/{id}")
    public R<AppointmentVO> detail(@PathVariable Long id) {
        return R.ok(appointmentQueryService.detail(id));
    }

    /** 改约:换日期/时段(先扣新号再还旧号,任一步失败整单回滚) */
    @Operation(summary = "改约")
    @PostMapping("/appointments/{id}/reschedule")
    public R<AppointmentVO> reschedule(@PathVariable Long id,
                                       @Valid @RequestBody AppointmentRescheduleDTO dto) {
        appointmentRescheduleService.reschedule(id, dto.getDate(), dto.getTimeSlot());
        return R.ok(appointmentQueryService.detail(id));
    }

    /** 到店签到:只能当天签,一次有效,返回排队号 */
    @Operation(summary = "到店签到")
    @PostMapping("/appointments/{id}/checkin")
    public R<CheckinEntity> checkin(@PathVariable Long id) {
        return R.ok(checkinService.checkin(id));
    }

    /**
     * 取消预约(★ 不是取消订单)。
     * 预约作废 + 号源归还,但订单保留并回到「已支付待约号」——
     * 用户可以重新预约,或者去订单页取消订单走退款。
     */
    @Operation(summary = "取消预约")
    @PostMapping("/appointments/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id,
                          @RequestBody(required = false) java.util.Map<String, String> body) {
        appointmentCancelService.cancel(id, body == null ? null : body.get("reason"));
        return R.ok();
    }
}
