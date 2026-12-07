package com.kangjian.cloud.admin.log;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志(sys_oper_log)。
 *
 * <p>表里没有 deleted 列 → 不继承 BaseEntity(日志不删,只按时间归档)。
 * 注意全局配置里 {@code logic-delete-field: deleted} 只对实体中<b>存在</b>的
 * 同名属性生效,本实体没有该属性,所以不会被自动拼上 {@code deleted = 0}。
 */
@Data
@TableName("sys_oper_log")
public class OperLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模块标题,如"套餐管理" */
    private String title;

    /** 0其他 1新增 2修改 3删除 4查询 */
    private Integer businessType;

    /** 类名#方法名(截断到 200) */
    private String method;

    private String requestMethod;

    private String requestUri;

    /** 操作人 sys_user.id */
    private Long operId;

    private String operName;

    private String deptName;

    private String ip;

    /** 请求参数(已脱敏,截断到 4000 字符) */
    private String params;

    /** 0失败 1成功 */
    private Integer status;

    private String errorMsg;

    private Integer costMs;

    private LocalDateTime createTime;
}
