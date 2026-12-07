package com.kangjian.cloud.config;

import com.kangjian.cloud.security.AuthInterceptor;
import com.kangjian.cloud.security.PermissionInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final PermissionInterceptor permissionInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 先认证(AuthInterceptor),再鉴权(PermissionInterceptor)。
        // 顺序不能反:权限判断要读 UserContext.getUserId(),那是认证阶段填进去的;
        // 反过来的话权限拦截器拿到 null,所有管理端请求都会 403。
        registry.addInterceptor(authInterceptor)
                .order(1)
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/c/ping",              // 健康检查
                        "/api/c/packages",          // 套餐列表(游客能看)
                        "/api/c/packages/**",       // 套餐详情
                        "/api/c/categories",        // 分类
                        "/api/c/stores",            // 门店
                        "/api/c/auth/**",           // 发验证码 + 登录
                        // MIS 登录本身不能要求登录。只放行这一个接口:
                        //   /api/admin/** 其余全部要在 AuthInterceptor 里校验 role=admin
                        "/api/admin/auth/login",
                        // 支付宝回调:服务端跳转/通知,没有也拿不到 JWT,必须放行
                        "/api/c/pay/alipay/**",
                        "/error"
                );

        // 接口级权限:按 /api/admin/{域} + 请求方法推导权限点(规则见 PermissionInterceptor)
        registry.addInterceptor(permissionInterceptor)
                .order(2)
                .addPathPatterns("/api/admin/**");
    }
}
