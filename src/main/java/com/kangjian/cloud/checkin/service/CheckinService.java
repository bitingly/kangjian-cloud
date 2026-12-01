package com.kangjian.cloud.checkin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 到店签到。
 *
 * 规则:
 *  ① 只能签自己的预约,且必须【待体检】(已取消/已完成都不行);
 *  ② 只能【体检当天】签到(提前/过期都不行 —— 真实体检中心就是这么卡的);
 *  ③ uk_checkin_appt 唯一索引:一次预约只能签一次(重复点不会重复发排队号);
 *  ④ 排队号 = 当天该门店已签到人数 + 1,格式 A012。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckinService {

    private final AppointmentMapper appointmentMapper;
    private final CheckinMapper checkinMapper;

    @Transactional(rollbackFor = Exception.class)
    public CheckinEntity checkin(Long appointmentId) {
        Long customerId = UserContext.getUserId();

        AppointmentEntity appt = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, appointmentId)
                .eq(AppointmentEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (appt == null) {
            throw new BizException("预约不存在");
        }
        if (!Integer.valueOf(0).equals(appt.getStatus())) {
            throw new BizException("该预约不是待体检状态,无法签到");
        }

        // 幂等:已经签到过 → 直接返回原记录
        CheckinEntity exist = checkinMapper.selectOne(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getAppointmentId, appt.getId())
                .last("limit 1"));
        if (exist != null) {
            log.info("[签到] 重复签到,返回原排队号 apptNo={} queueNo={}", appt.getApptNo(), exist.getQueueNo());
            return exist;
        }

        LocalDate today = LocalDate.now();
        if (!today.equals(appt.getExamDate())) {
            throw new BizException("只能在体检当天签到,您的预约日期是 " + appt.getExamDate());
        }

        // 排队号:当天该门店签到数 + 1
        Long countToday = checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .ge(CheckinEntity::getCheckinTime, today.atStartOfDay()));
        int seq = (countToday == null ? 0 : countToday.intValue()) + 1;

        CheckinEntity c = new CheckinEntity();
        c.setAppointmentId(appt.getId());
        c.setCheckinTime(LocalDateTime.now());
        c.setCheckinType(1);                                  // 1 扫码
        c.setQueueNo(String.format("A%03d", seq));
        checkinMapper.insert(c);

        log.info("[签到] 成功 apptNo={} member={} queueNo={}", appt.getApptNo(), appt.getMemberName(), c.getQueueNo());
        return c;
    }

    /** 查某个预约有没有签到(给 VO 用) */
    public CheckinEntity findByAppointmentId(Long appointmentId) {
        return checkinMapper.selectOne(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getAppointmentId, appointmentId)
                .last("limit 1"));
    }
}