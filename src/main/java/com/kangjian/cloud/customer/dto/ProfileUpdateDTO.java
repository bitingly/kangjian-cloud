package com.kangjian.cloud.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改个人资料(只允许改这三样)。
 * ★ 手机号/身份证/邮箱不允许自己改:要走验证码的变更流程,否则谁都能改掉别人的
 */
@Data
@Schema(description = "修改个人资料")
public class ProfileUpdateDTO {

    @Size(max = 50, message = "姓名过长")
    @Schema(description = "姓名", example = "刘先生")
    private String name;

    @Schema(description = "性别 1男 0女", example = "1")
    private Integer gender;

    @Schema(description = "生日 yyyy-MM-dd", example = "2003-05-12")
    private String birthday;
}