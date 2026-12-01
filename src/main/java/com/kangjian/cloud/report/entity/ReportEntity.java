package com.kangjian.cloud.report.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 体检报告(app_report)。
 * ★ 表里没有 deleted 列 → 不继承 BaseEntity(报告是结果数据,不做逻辑删除)
 * ★ uk_report_exam:一次体检记录只产生一份报告
 */
@Data
@TableName("app_report")
public class ReportEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String reportNo;

    private Long examRecordId;

    private Long customerId;

    private Long appointmentId;

    /** 0待生成 1生成中 2成功 3失败 */
    private Integer status;

    private Long fileId;

    private LocalDateTime generatedTime;

    private Integer retryCount;

    private String errorMsg;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}