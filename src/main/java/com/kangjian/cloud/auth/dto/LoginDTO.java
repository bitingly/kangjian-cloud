package com.kangjian.cloud.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@Schema(description = "登录DTO")
public class LoginDTO {
    @NotBlank(message = "用户名或邮箱不能为空")
    @Schema(description = "用户名或邮箱", example = "test")
    private String account;
    /** BCrypt 只处理前 72 字节,超长密码除了白烧 CPU 没有任何意义(P1-16);不加 min:别挡住历史短密码用户 */
    @NotBlank(message = "密码不能为空")
    @Size(max = 72, message = "密码过长")
    @Schema(description = "密码", example = "123456")
    private String password;
}
