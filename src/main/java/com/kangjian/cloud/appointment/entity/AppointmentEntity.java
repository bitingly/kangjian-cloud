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
 * ★ 三个唯一索引就是三道护栏:
 *     uk_appt_no          预约单号唯一
 *     uk_appt_order_item  一条订单明细只能预约一次(并发重复预约的最终拦截)
 *     uk_appt_idem        幂等键唯一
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

    /** 来源订单明细(唯一索引 → 一条明细只能约一次) */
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

    /** 0待体检 1已完成 2已取消 3已改约 */
    private Integer status;

    private String cancelReason;

    private String idempotentKey;
}
