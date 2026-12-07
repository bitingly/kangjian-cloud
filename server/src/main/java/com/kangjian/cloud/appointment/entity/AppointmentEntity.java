package com.kangjian.cloud.appointment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;

import java.time.LocalDate;

/**
 * 预约单(app_appointment):一次履约 —— 谁、哪天、去哪家店、查什么套餐。
 * <p>
 * 表中有 deleted 列,继承 BaseEntity;id 需自行声明;exam_date 为 DATE,用 LocalDate。
 * <p>
 * 唯一索引现状:
 * uk_appt_no          预约单号唯一,生效;
 * uk_appt_order_item  已在 V9 删除,允许取消预约后同一明细重新预约;
 * uk_appt_idem        V1 建在 idempotent_key 上,但全项目未给该列赋值,恒为 NULL,索引无实际作用;
 *                     约号幂等由 AppointmentCreateService 按 order_id 查重保证。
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
     * 0待体检 1已完成 2已取消 3已改约 —— 四个值都有写入方:
     * <ul>
     *   <li>0 创建(AppointmentCreateService)</li>
     *   <li>1 叫号「完成体检」时置为已完成(ReportGenerateService,与报告单生成同一事务)</li>
     *   <li>2 取消(CancelService)</li>
     *   <li>3 改约(RescheduleService)</li>
     * </ul>
     */
    private Integer status;

    private String cancelReason;
}
