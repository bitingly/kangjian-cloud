package com.kangjian.cloud.auth.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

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
        /**
         * MIS 端的角色编码(如 super_admin / operator)。C 端登录时为空。
         * 前端只用来展示,真正的鉴权在服务端 PermissionInterceptor。
         */
        private List<String> roles;
        /**
         * MIS 端的权限点(如 admin:package:write)。super_admin 返回 ["*"]。
         * 前端拿它控制菜单与按钮显隐 —— 这只是体验,不是安全边界:
         * 同一个权限点在服务端每个请求上还会再校验一次。
         */
        private List<String> permissions;
    }
}