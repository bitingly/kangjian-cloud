package com.kangjian.cloud.product.schedule.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
@Data
@TableName("pms_schedule")
public class ScheduleEntity {
    /** 主键 ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 门店 ID(对应 pms_store) */
    private Long storeId;

    /** 套餐 ID(对应 pms_package) */
    private Long packageId;

    /** 体检日期 */
    private LocalDate examDate;

    /** 时间段,如 08:00-08:30 */
    private String timeSlot;

    /** 可预约总量(容量) */
    private Integer capacity;

    /** 已预约数量 */
    private Integer booked;

    /** 版本号(乐观锁) */
    private Integer version;

    /** 状态:1 可预约 0 停止预约 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;
}