package com.kangjian.cloud.report.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 体检报告(app_report)。
 * 表里没有 deleted 列 → 不继承 BaseEntity(报告是结果数据,不做逻辑删除)
 * uk_report_exam:一次体检记录只产生一份报告
 *
 * <p>报告内容只有一条来源:医生在 MIS 逐项录入 → 审核 → 结构化结果
 * (明细在 app_report_item,结论在 conclusion / advice / exam_doctor)。
 *
 * <p><b>PDF 原件的上传 / 下载已下线</b>,所以这里不再映射 file_* 与 status 字段:
 * 那几列是历史遗留,库里仍在(可空),代码不读也不写,老数据不受影响。
 * 报告推进到哪一步统一看 {@code app_exam_record.status}
 * (0 未开始 / 1 录入中 / 2 待审核 / 3 已审核),不再维护两套状态。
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

    /** 总检结论(医生审核时填写) */
    private String conclusion;

    /** 健康建议 */
    private String advice;

    /** 主检医生姓名(导出报告签字用;不存 id,报告是留档凭证,医生离职后名字仍要能显示) */
    private String examDoctor;

    private LocalDateTime generatedTime;

    private Integer retryCount;

    private String errorMsg;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
