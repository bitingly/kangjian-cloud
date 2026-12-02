package com.kangjian.cloud.appointment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;

/**
 * 预约单 Mapper。
 * ★ 单表增删改查用 BaseMapper 就够,不需要自定义 SQL
 * ★ 包名必须是 .mapper(项目 @MapperScan 扫的是 com.kangjian.cloud.**.mapper)
 */
public interface AppointmentMapper extends BaseMapper<AppointmentEntity> {
}