package com.kangjian.cloud.customer.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 家庭成员(前端 Family.vue 表格列:name / relation / age / phone / idCard) */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "家庭成员")
public class FamilyMemberVO {

    @Schema(description = "id")
    private Long id;

    @Schema(description = "姓名", example = "张阿姨")
    private String name;

    @Schema(description = "与本人关系", example = "母亲")
    private String relation;

    @Schema(description = "年龄(由生日推算)", example = "55")
    private Integer age;

    @Schema(description = "性别 1男 0女", example = "0")
    private Integer gender;

    @Schema(description = "手机号(脱敏)", example = "139****1234")
    private String phone;

    @Schema(description = "身份证(脱敏)", example = "110***1234")
    private String idCard;
}