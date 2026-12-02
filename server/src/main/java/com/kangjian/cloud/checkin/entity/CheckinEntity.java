package com.kangjian.cloud.checkin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 到店签到(app_checkin)。
 * uk_checkin_appt:一次预约只能签到一次
 * uk_checkin_store_date_queue(store_id, checkin_date, queue_no):
 *     排队号【按门店、按天】独立编号,并发重号时由它兜底(插入失败 → 号 +1 重试)
 * 表里没有 deleted → 不继承 BaseEntity
 */
@Data
@TableName("app_checkin")
public class CheckinEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long appointmentId;

    /**
     * 门店 id(从 app_appointment 冗余过来)。
     * 不冗余就得 JOIN 预约表才能按门店统计排队号,而本表原来根本没有门店维度(
     */
    private Long storeId;

    /** 签到日期(冗余 checkin_time 的日期部分),排队号唯一索引 / 当天计数都按它 */
    private LocalDate checkinDate;

    private LocalDateTime checkinTime;

    /** 1扫码 2手机号 3手工 */
    private Integer checkinType;

    /** 排队号 A012 */
    private String queueNo;

    /** 队列状态:0 等待 1 已叫号 2 检查中 3 已完成 */
    private Integer queueStatus;

    /** 叫号时间 */
    private LocalDateTime callTime;

    private Long operId;

    private String remark;
}