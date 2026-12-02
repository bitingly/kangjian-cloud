package com.kangjian.cloud.config;

import com.kangjian.cloud.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/c/ping",              // 健康检查
                        "/api/c/packages",          // 套餐列表(游客能看)
                        "/api/c/packages/**",       // 套餐详情
                        "/api/c/categories",        // 分类
                        "/api/c/stores",            // 门店
                        "/api/c/auth/**",           // 发验证码 + 登录
                        // ★ MIS 登录本身不能要求登录。只放行这一个接口:
                        //   /api/admin/** 其余全部要在 AuthInterceptor 里校验 role=admin
                        "/api/admin/auth/login",
                        // ★ 支付宝回调:服务端跳转/通知,没有也拿不到 JWT,必须放行
                        "/api/c/pay/alipay/**",
                        "/error"
                );
    }
}
