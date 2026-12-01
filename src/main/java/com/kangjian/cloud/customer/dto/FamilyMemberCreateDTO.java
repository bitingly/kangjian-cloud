package com.kangjian.cloud.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新增家庭成员。前端发的是 { name, relation, gender, age, phone } */
@Data
@Schema(description = "新增家庭成员")
public class FamilyMemberCreateDTO {

    @NotBlank(message = "请输入姓名")
    @Size(max = 50, message = "姓名过长")
    @Schema(description = "姓名", example = "张阿姨")
    private String name;

    @NotBlank(message = "请选择关系")
    @Size(max = 20, message = "关系过长")
    @Schema(description = "与本人关系", example = "母亲")
    private String relation;

    @Schema(description = "性别 1男 0女", example = "0")
    private Integer gender;

    /** 前端只收年龄;入库时换算成生日(当年 - 年龄 的 1 月 1 日) */
    @Min(value = 0, message = "年龄不合法")
    @Max(value = 120, message = "年龄不合法")
    @Schema(description = "年龄", example = "55")
    private Integer age;

    @Size(max = 20, message = "手机号过长")
    @Schema(description = "手机号", example = "13900001234")
    private String phone;
}