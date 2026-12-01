package com.kangjian.cloud.checkin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 到店签到(app_checkin)。
 * ★ uk_checkin_appt:一次预约只能签到一次
 * ★ 表里没有 deleted → 不继承 BaseEntity
 */
@Data
@TableName("app_checkin")
public class CheckinEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long appointmentId;

    private LocalDateTime checkinTime;

    /** 1扫码 2手机号 3手工 */
    private Integer checkinType;

    /** 排队号 A012 */
    private String queueNo;

    private Long operId;

    private String remark;
}