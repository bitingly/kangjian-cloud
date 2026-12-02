package com.kangjian.cloud.auth.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@Schema(description = "登录结果")
public class LoginVO {

    @Schema(description = "JWT token,后续请求放 Header 的 Authorization")
    private String token;

    @Schema(description = "用户信息")
    private UserInfo user;

    @Data
    @Builder
    @Schema(description = "登录用户信息")
    public static class UserInfo {
        private String email;
        private Long id;
        /** 显示名(realName 优先,nickname 兜底) */
        private String name;
        private String nickname;
        private String phone;
        private String avatar;
        /** customer / admin */
        private String role;
    }
}