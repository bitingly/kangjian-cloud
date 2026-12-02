package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字段级变更审计(sys_audit_log)。MIS「审计日志」页【只读】。
 * 同样没有 deleted / update_time → 不继承 BaseEntity。
 */
@Data
@TableName("sys_audit_log")
public class AuditLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 被审计表 */
    private String tableName;

    /** 业务主键 */
    private Long bizId;

    private String bizNo;

    /** 变更字段 */
    private String fieldName;

    private String oldValue;

    private String newValue;

    private Long operId;

    private String operName;

    private LocalDateTime operTime;

    private String remark;
}
