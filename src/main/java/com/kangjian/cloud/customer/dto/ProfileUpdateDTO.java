package com.kangjian.cloud.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改个人资料(只允许改这三样)。
 * ★ 手机号/身份证/邮箱不允许自己改:要走验证码的变更流程,否则谁都能改掉别人的
 * ★ 性别语义【以库为准】:V1__init.sql 的 cus_customer.gender TINYINT '0未知 1男 2女'
 */
@Data
@Schema(description = "修改个人资料")
public class ProfileUpdateDTO {

    @Size(max = 50, message = "姓名过长")
    @Schema(description = "姓名", example = "刘先生")
    private String name;

    @Min(value = 0, message = "性别取值不合法")
    @Max(value = 2, message = "性别取值不合法")
    @Schema(description = "性别 0未知 1男 2女", example = "1")
    private Integer gender;

    @Schema(description = "生日 yyyy-MM-dd", example = "2003-05-12")
    private String birthday;
}