package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志(sys_oper_log)。MIS「操作日志」页【只读】。
 * ★ 表里没有 update_time / deleted 列 → 不能继承 BaseEntity,
 *   否则 MP 会给每条 SQL 拼 "AND deleted = 0" → Unknown column 'deleted'。
 * ★ 列名和前端不一致的地方(由 LogAdminHandler 映射):
 *     title → module,oper_name → username,business_type → action,
 *     request_method → method,request_uri → url,create_time → createTime
 */
@Data
@TableName("sys_oper_log")
public class OperLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模块标题 */
    private String title;

    /** 0其他 1新增 2修改 3删除 4查询 */
    private Integer businessType;

    /** Java 方法名 */
    private String method;

    /** GET / POST ... */
    private String requestMethod;

    /** 请求 URI */
    private String requestUri;

    private Long operId;

    /** 操作人 */
    private String operName;

    private String deptName;

    private String ip;

    /** 请求参数(脱敏) */
    private String params;

    /** 0失败 1成功 */
    private Integer status;

    private String errorMsg;

    /** 耗时(毫秒) */
    private Integer costMs;

    private LocalDateTime createTime;
}
