package com.kangjian.cloud.product.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.vo.ScheduleDateVo;
import com.kangjian.cloud.product.schedule.vo.ScheduleVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;


@Service
@RequiredArgsConstructor
public class ScheduleService {
    private final ScheduleMapper scheduleMapper;
    /** 读排期时顺手把余量写进 Redis,下单扣号才能命中预扣;不写也只是少一层挡板,不影响正确性 */
    private final ScheduleStockService scheduleStockService;

    /**
     * 根据套餐 ID、门店 ID、日期查询预约时间
     */
    public List<ScheduleVo> listByDate(Long packageId, Long storeId, LocalDate date) {
        if (packageId == null) {
            throw new BizException("请先选择体检套餐");
        }
        if (date == null) {
            throw new BizException("请选择预约日期");
        }
        List<ScheduleEntity> e = scheduleMapper.selectList(new LambdaQueryWrapper<ScheduleEntity>()
                .eq(ScheduleEntity::getPackageId, packageId)
                .eq(storeId != null, ScheduleEntity::getStoreId, storeId)
                .eq(ScheduleEntity::getExamDate, date)
                .eq(ScheduleEntity::getStatus, 1)
                .orderByAsc(ScheduleEntity::getTimeSlot));
        if (e == null || e.isEmpty()) {
            return Collections.emptyList();
        }
        // 用户正在挑时段,把每个时段的真实余量预热进 Redis:
        // 选完日期马上就要下单,这一步预热决定了扣号时能不能被 Redis 挡住
        for (ScheduleEntity s : e) {
            scheduleStockService.warmUp(s);
        }
        return e.stream().map(ScheduleService::toVo).toList();
    }
    /** 日期范围号源摘要(结算页 14 天号源条) */
    public List<ScheduleDateVo> listDailyRemaining(Long packageId, Long storeId,
                                                   LocalDate from, LocalDate to) {
        if (packageId == null) {
            throw new BizException("请先选择体检套餐");
        }
        if (from == null || to == null) {
            throw new BizException("请选择日期范围");
        }
        if (from.isAfter(to)) {
            throw new BizException("开始日期不能晚于结束日期");
        }
        if (ChronoUnit.DAYS.between(from, to) > 30) {
            throw new BizException("请选择 31 天以内的日期范围");
        }

        List<ScheduleDateVo> list = scheduleMapper.selectDailyRemaining(packageId, storeId, from, to);
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        for (ScheduleDateVo v : list) {
            int remaining = v.getRemaining() == null ? 0 : v.getRemaining();
            v.setRemaining(remaining);
            v.setAvailable(remaining > 0);        // 展示逻辑在 Java
        }
        return list;
    }
    /**
     * Entity -> Vo。
     */
    private static ScheduleVo toVo(ScheduleEntity e) {
        if (e == null) {
            return null;
        }
        int capacity = e.getCapacity() == null ? 0 : e.getCapacity();
        int booked = e.getBooked() == null ? 0 : e.getBooked();

        return ScheduleVo.builder()
                .id(e.getId())
                .timeSlot(e.getTimeSlot())
                .capacity(capacity)
                .booked(booked)
                .remaining(Math.max(0, capacity - booked))
                .build();
    }
}

