package com.kangjian.cloud.exam.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 体检记录(app_exam_record)。
 * <p>
 * 一次预约对应一条体检记录(uk_exam_appt),记录挂在报告上:app_report.exam_record_id。
 * 所以"出报告"必须先把体检记录建出来,报告不能凭空挂在预约上。
 * 表里没有 deleted 列,不做逻辑删除。
 */
@Data
@TableName("app_exam_record")
public class ExamRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long appointmentId;

    private String memberName;

    private String memberIdCardMask;

    /** 责任医生(sys_user.id),演示环境不指定 */
    private Long doctorId;

    /**
     * 0未开始 1录入中 2待审核 3已审核
     */
    private Integer status;

    /** 异常项数,生成报告时统计写入 */
    private Integer abnormalCount;

    /**
     * 乐观锁版本号(V26)。
     * <p>
     * 录音录入是「全量覆盖」:先删明细再插,两个医生同时保存时后到的会把先到的静默覆盖掉。
     * 明细写完之后更新本行,带上这个 version 作条件;版本过期 → 影响 0 行 → 事务整体回滚。
     * <p>
     * <b>只在需要并发保护的更新里显式 setVersion</b>(见 ReportFillService.updateExam)。
     * 为 null 时 MyBatis-Plus 跳过乐观锁检查,所以 ReportGenerateService 那种
     * "new 一个空实体只改 status" 的写法行为不变。
     */
    @Version
    private Integer version;

    private LocalDateTime submitTime;

    private LocalDateTime auditTime;

    private Long auditBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
