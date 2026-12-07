package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 改约(换日期/时段)。
 * <p>
 * 顺序必须"先扣新号,再还旧号,最后改预约单":若先还旧号,新号已满导致回滚时旧号已退回,
 * 用户会丢失原预约。整个方法一个事务,任一步失败号源与预约单都回到原样。
 * <p>
 * 改约同样受"同一体检人同一天同一门店不能重复"约束,复用 AppointmentDuplicateChecker(排除自身)。
 * 成功后 status 置 3(已改约);3 仍属有效预约,可再次改约、取消或签到。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentRescheduleService {

    private final AppointmentMapper appointmentMapper;
    private final ScheduleMapper scheduleMapper;
    /** 扣新号 / 还旧号都走 Redis 预扣层,和约号共用同一套补偿规则 */
    private final ScheduleStockService scheduleStockService;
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

        // 改到"同一门店同一天"时不能和该体检人的其他有效预约撞车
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

        // 先扣新号(Redis 预扣 + 库条件更新);库扣不成会抛异常,旧号此时还没动
        scheduleStockService.deduct(target.getId(), 1);
        // 再还旧号:库加成功、事务提交后才回补 Redis
        if (appt.getScheduleId() != null) {
            scheduleStockService.release(appt.getScheduleId(), 1);
        }

        AppointmentEntity update = new AppointmentEntity();
        update.setId(appt.getId());
        update.setScheduleId(target.getId());
        update.setExamDate(examDate);
        update.setTimeSlot(timeSlot);
        update.setStatus(3);                                   // 3 已改约
        appointmentMapper.updateById(update);

        log.info("[预约] 改约成功 apptNo={} {} {} → {} {}",
                appt.getApptNo(), appt.getExamDate(), appt.getTimeSlot(), examDate, timeSlot);
        return appointmentMapper.selectById(appt.getId());
    }
}