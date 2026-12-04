package com.kangjian.cloud.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 登录拦截器:只拦 /api/** ,放行清单在 WebMvcConfig 里配。
 *
 * <p>MIS 管理端(/api/admin/**)额外要求 token 里的 role 必须是 admin:
 * C 端用户拿 customer token 打管理接口会 403(而不是 401),不会被当成"登录过期"。
 * 登录接口 /api/admin/auth/login 在 WebMvcConfig 里放行,根本不进这个方法。
 * C 端 /api/c/** 的行为不变(admin token 打 C 端接口仍然放行,和改造前一样)。
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    /** MIS 管理端接口前缀 */
    private static final String ADMIN_API_PREFIX = "/api/admin/";

    /** MIS 管理端要求的角色(AdminAuthController.login → AuthService.adminLogin 签发的就是 admin) */
    private static final String ADMIN_ROLE = "admin";

    private final JwtUtil jwtUtil;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        // ① 取 Header
        String header = request.getHeader("Authorization");

        // ② 必须 Bearer 开头
        if (header == null || !header.startsWith("Bearer ")) {
            return unauthorized(response);
        }

        // ③ 截出 token
        String token = header.substring("Bearer ".length()).trim();

        // ④ 解析
        Claims claims = jwtUtil.parse(token);
        if (claims == null) {
            return unauthorized(response);
        }

        // ⑤ 取身份(先不写 ThreadLocal)
        Long userId = jwtUtil.getUserId(claims);
        String role = jwtUtil.getRole(claims);

        // ⑥ MIS 管理端:必须 role = admin(C 端 customer token 不能用管理接口)
        //    注意顺序:preHandle 返回 false 时 Spring 不会回调 afterCompletion,
        //    若先 set 再 403,userId 会残留在当前线程上,被后续"放行路径"的请求读到(串号)。
        //    所以角色校验通过之后才写上下文。
        if (isAdminApi(request) && !ADMIN_ROLE.equals(role)) {
            return forbidden(response);
        }

        // ⑦ 校验通过,记到 ThreadLocal(afterCompletion 里统一 clear)
        UserContext.set(userId, role);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 一定要清!否则下一个请求复用线程时会拿到上一个用户的信息
        UserContext.clear();
    }

    private boolean isAdminApi(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith(ADMIN_API_PREFIX);
    }

    /** 直接写 401:格式和 R 一致,前端 request.js 会自动跳登录 */
    private boolean unauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(200);        // 业务失败也是 HTTP 200(前端按 code 判断)
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"msg\":\"登录已过期,请重新登录\",\"data\":null}");
        return false;
    }

    /** 已登录但角色不够:403 —— 前端只会弹提示,不会把人踢回登录页 */
    private boolean forbidden(HttpServletResponse response) throws IOException {
        response.setStatus(200);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":403,\"msg\":\"没有管理员权限\",\"data\":null}");
        return false;
    }
}
