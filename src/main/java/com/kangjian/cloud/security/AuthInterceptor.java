package com.kangjian.cloud.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/** 登录拦截器:只拦 /api/**,放行清单在 WebMvcConfig 里配 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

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

        // ⑤ 成功:记到 ThreadLocal,放行
        UserContext.set(jwtUtil.getUserId(claims), jwtUtil.getRole(claims));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // ★ 一定要清!否则下一个请求复用线程时会拿到上一个用户的信息
        UserContext.clear();
    }

    /** 直接写 401:格式和 R 一致,前端 request.js 会自动跳登录 */
    private boolean unauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(200);        // ★ 业务失败也是 HTTP 200(前端按 code 判断)
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"msg\":\"登录已过期,请重新登录\",\"data\":null}");
        return false;
    }
}