package com.kangjian.cloud.product.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.vo.ScheduleVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;


@Service
@RequiredArgsConstructor
public class ScheduleService {
    private final ScheduleMapper scheduleMapper;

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
        return e.stream().map(ScheduleService::toVo).toList();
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

