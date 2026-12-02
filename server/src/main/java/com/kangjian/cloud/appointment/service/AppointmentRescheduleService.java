package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 改约(换日期/时段)。
 *
 * 顺序很关键:★ 先扣新号,再还旧号,最后改预约单
 *   反过来先还旧号:万一新号已满 → 事务回滚 → 旧号也退回去了 → 用户丢了原预约 ✗
 * 整个方法一个事务:任何一步失败,号源和预约单都回到原样 ✓
 *
 * ★ P1-7:改约也要过"同一体检人同一天同一门店不能重复预约"这条规则,
 *   和约号共用 {@link AppointmentDuplicateChecker}(排除自己,否则自己和自己重复)。
 *
 * ★ P1-8:改约成功后 status 置 3(已改约),不再是死的枚举值。
 *   3 仍然算"有效预约":列表默认过滤只排除 2(已取消),所以还能看到;
 *   改约/取消/签到三个入口的前置状态都放开了 0 和 3,所以改约后还能再改、能取消、能签到。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentRescheduleService {

    private final AppointmentMapper appointmentMapper;
    private final ScheduleMapper scheduleMapper;
    /** "同一体检人同一天同一门店不能重复预约" —— 和约号共用同一条规则 */
    private final AppointmentDuplicateChecker duplicateChecker;

    /** 可以改约的状态:0 待体检 / 3 已改约(改过一次还能再改,不然第二次改约就被自己挡住了) */
    private static final java.util.List<Integer> RESCHEDULABLE_STATUS = java.util.List.of(0, 3);

    @Transactional(rollbackFor = Exception.class)
    public AppointmentEntity reschedule(Long appointmentId, String date, String timeSlot) {
        Long customerId = UserContext.getUserId();

        AppointmentEntity appt = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, appointmentId)
                .eq(AppointmentEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (appt == null) {
            throw new BizException("预约不存在");
        }
        if (!RESCHEDULABLE_STATUS.contains(appt.getStatus())) {
            throw new BizException("只有待体检的预约可以改约");
        }

        LocalDate examDate;
        try {
            examDate = LocalDate.parse(date.trim());
        } catch (DateTimeParseException e) {
            throw new BizException("体检日期格式不正确");
        }

        // ★ P1-7:改到"同一门店同一天"时不能和该体检人的其他有效预约撞车
        //   (excludeAppointmentId = 自己:同一天只换时段时,自己当然也算在库里)
        duplicateChecker.assertNoDuplicate(appt.getStoreId(), examDate,
                appt.getMemberName(), appt.getMemberPhone(), appt.getId());

        // 找新号源(和原预约同套餐同门店)
        ScheduleEntity target = scheduleMapper.selectOne(new LambdaQueryWrapper<ScheduleEntity>()
                .eq(ScheduleEntity::getPackageId, appt.getPackageId())
                .eq(ScheduleEntity::getStoreId, appt.getStoreId())
                .eq(ScheduleEntity::getExamDate, examDate)
                .eq(ScheduleEntity::getTimeSlot, timeSlot)
                .eq(ScheduleEntity::getStatus, 1)
                .last("limit 1"));
        if (target == null) {
            throw new BizException("该日期时段不可预约,请换一个");
        }
        if (target.getId().equals(appt.getScheduleId())) {
            throw new BizException("新时段和原时段相同,无需改约");
        }

        // ★ 先扣新号
        if (scheduleMapper.book(target.getId(), 1) == 0) {
            throw new BizException("该时段已约满,请换一个时段");
        }
        // 再还旧号
        if (appt.getScheduleId() != null) {
            scheduleMapper.release(appt.getScheduleId(), 1);
        }

        AppointmentEntity update = new AppointmentEntity();
        update.setId(appt.getId());
        update.setScheduleId(target.getId());
        update.setExamDate(examDate);
        update.setTimeSlot(timeSlot);
        update.setStatus(3);                                   // ★ P1-8:3 已改约
        appointmentMapper.updateById(update);

        log.info("[预约] 改约成功 apptNo={} {} {} → {} {}",
                appt.getApptNo(), appt.getExamDate(), appt.getTimeSlot(), examDate, timeSlot);
        return appointmentMapper.selectById(appt.getId());
    }
}