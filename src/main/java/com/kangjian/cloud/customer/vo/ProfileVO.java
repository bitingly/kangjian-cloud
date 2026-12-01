package com.kangjian.cloud.customer.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 个人中心展示对象。
 * ★ 手机号、身份证【脱敏后】返回 —— 前端也标了"已脱敏,不可修改"
 * ★ 字段名对齐前端 Profile.vue:name / phone / idCard / gender / birthday / memberLevelName
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "个人中心")
public class ProfileVO {

    @Schema(description = "姓名/昵称", example = "刘先生")
    private String name;

    @Schema(description = "手机号(脱敏)", example = "138****8000")
    private String phone;

    @Schema(description = "身份证(脱敏)", example = "110***1234")
    private String idCard;

    @Schema(description = "性别 0未知 1男 2女", example = "1")
    private Integer gender;

    @Schema(description = "生日 yyyy-MM-dd", example = "2003-05-12")
    private String birthday;

    @Schema(description = "会员等级名", example = "普通会员")
    private String memberLevelName;

    @Schema(description = "会员等级码", example = "1")
    private Integer level;

    @Schema(description = "邮箱(脱敏)")
    private String email;
}