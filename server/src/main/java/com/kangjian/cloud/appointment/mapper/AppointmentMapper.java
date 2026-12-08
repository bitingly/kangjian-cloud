package com.kangjian.cloud.appointment.mapper;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;

/**
 * 预约单 Mapper。
 * 包名必须是 .mapper(项目 @MapperScan 扫的是 com.kangjian.cloud.**.mapper)
 */
public interface AppointmentMapper extends BaseMapper<AppointmentEntity> {

    /** 取消和改约争用同一份快照。再次改约仍是状态 3，必须比较原号源。 */
    default int updateIfUnchanged(AppointmentEntity original, AppointmentEntity changes) {
        LambdaUpdateWrapper<AppointmentEntity> where = new LambdaUpdateWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, original.getId())
                .eq(AppointmentEntity::getCustomerId, original.getCustomerId())
                .eq(AppointmentEntity::getStatus, original.getStatus());
        if (original.getScheduleId() == null) {
            where.isNull(AppointmentEntity::getScheduleId);
        } else {
            where.eq(AppointmentEntity::getScheduleId, original.getScheduleId());
        }
        return update(changes, where);
    }
}
