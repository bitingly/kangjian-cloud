package com.kangjian.cloud.appointment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;

import java.time.LocalDate;

/**
 * 预约单(app_appointment)—— 一次"履约":谁、哪天、去哪家店、查什么套餐。
 *
 * ★ 表里有 deleted 列 → 继承 BaseEntity(逻辑删除),create_time/update_time 也在父类
 * ★ id 必须自己声明 —— BaseEntity 里没有 id
 * ★ exam_date 是 DATE 类型 → 用 LocalDate(不是 LocalDateTime)
 * ★ 唯一索引现状(和 DDL / 迁移保持一致,别再照旧文档写"三道护栏"):
 *     uk_appt_no          预约单号唯一 —— 仍然生效
 *     uk_appt_order_item  已被 V9__drop_uk_appt_order_item.sql 删掉(取消预约后允许同一明细重新预约)
 *     uk_appt_idem        V1 建了 idempotent_key 上的唯一索引,但本类【不映射该列】:
 *                         全项目没有任何地方给 idempotent_key 赋值,列恒为 NULL,索引名存实亡。
 *                         约号的幂等由 AppointmentCreateService 第②步(按 order_id 查有效预约)保证,
 *                         所以这里删掉这个从未被读写的字段;想真用上那道索引要在 CreateService 里赋值,
 *                         那属于功能改动,不在本次清理范围。
 */
@Data
@TableName("app_appointment")
public class AppointmentEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 预约单号 AP20261128000001 */
    private String apptNo;

    /** 来源订单(可空:支持"先锁号后付款") */
    private Long orderId;

    /** 来源订单明细(可空;原来的 uk_appt_order_item 已被 V9 删除,同一明细允许重新预约) */
    private Long orderItemId;

    /** 下单人 */
    private Long customerId;

    /** 体检人(家庭成员 id,可空 = 本人) */
    private Long memberId;

    /** 体检人姓名 */
    private String memberName;

    /** 体检人身份证脱敏(110***1234),不存明文 */
    private String memberIdCardMask;

    /** 体检人手机号(门店核验/联系用) */
    private String memberPhone;

    private Long storeId;

    private Long packageId;

    /** 号源 id(pms_schedule),改约/取消时用它把号还回去 */
    private Long scheduleId;

    /** 体检日期(DB 是 DATE) */
    private LocalDate examDate;

    /** 时段文本,如 07:30-08:30(必须和号源表里完全一致) */
    private String timeSlot;

    /**
     * 0待体检 2已取消 3已改约 —— 都有写入方(AppointmentCreateService / CancelService / RescheduleService);
     * 1已完成 目前没有任何代码写入(体检完成流程未实现),属于预留值,展示层不要指望它会出现。
     */
    private Integer status;

    private String cancelReason;
}
