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
 * <p>报告文件由<b>体检机构出具、管理端上传 PDF</b>,系统不再拼文本/生成 docx/PDF:
 * <ul>
 *   <li>filePath / fileName / fileSize / uploadedBy / uploadedTime —— 上传后的文件元数据</li>
 *   <li>fileId 是改造前的占位列(指向 sys_file),已停用,保留只是为了不动表结构</li>
 * </ul>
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

    /** 0待上传 1上传中 2已上传 3上传失败(改造前的语义是 0待生成/2成功) */
    private Integer status;

    /** 已停用:改造前指向 sys_file.id */
    private Long fileId;

    /** 报告文件相对路径:只是 kj.report.upload-dir 下的文件名,不是完整磁盘路径 */
    private String filePath;

    /** 上传时的原始文件名(下载时展示给用户,如「张三-体检报告.pdf」) */
    private String fileName;

    /** 文件大小(字节) */
    private Long fileSize;

    /** 上传人(sys_user.id) */
    private Long uploadedBy;

    private LocalDateTime uploadedTime;

    private LocalDateTime generatedTime;

    private Integer retryCount;

    private String errorMsg;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
