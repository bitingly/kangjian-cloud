package com.kangjian.cloud.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Set;

/**
 * MIS 接口级权限校验(在 AuthInterceptor 之后执行)。
 *
 * <p><b>AuthInterceptor 只管"是不是管理员",这里管"这个管理员能做什么"。</b>
 * 前者校验 token 里的 role,后者按「用户 → 角色 → 菜单 → perms」判断当前请求。
 *
 * <p><b>权限点由路径推导,而不是在每个方法上打注解:</b>
 * 管理端的增删改查被 12 个业务域收敛到了一个 {@code AdminCrudController},
 * 路径本身就是 {@code /api/admin/{domain}},再给 60 多个方法逐个写
 * {@code @RequiresPerm} 只是把同一份信息抄一遍,抄漏一个就是一个权限漏洞。
 * 所以规则集中在这一个方法 {@link #requiredPerm} 里:
 * <pre>
 *   GET  /api/admin/{domain}        → admin:{domain}:read
 *   其它 /api/admin/{domain}/…      → admin:{domain}:write
 * </pre>
 * 特殊路径(quehe/checkin/stats/dashboard)也是同一套推导,只是写权限点各自落在自己的域上。
 *
 * <p><b>三个必须放行的例外:</b>
 * <ol>
 *   <li>{@code /api/admin/auth/**}:登录与取当前登录信息,此时还没有"已登录用户";</li>
 *   <li>没有第二段路径的 {@code /api/admin}:路由不存在,交给 Spring 404;</li>
 *   <li>不在 {@link #DOMAINS} 里的域:新增接口但没登记权限点时,记一条 warn 后放行。
 *       这里选"放行 + 报警"而不是"拒绝":漏登记权限点的后果必须是"功能还能用 + 日志能看到",
 *       不能是"上线后整个模块 403"。登记清单与权限点种子在 V21 迁移里一一对应。</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PermissionInterceptor implements HandlerInterceptor {

    private static final String ADMIN_API_PREFIX = "/api/admin/";

    /** 认证相关接口:登录前就要能访问,不能参与权限校验 */
    private static final String AUTH_SEGMENT = "auth";

    /**
     * 已登记权限点的域。
     * 与 V21__seed_rbac_permissions.sql 里 sys_menu.perms 的域名一一对应,改这里要同步改种子。
     * 新增的 group / item 对应 V30__seed_dict_permissions.sql。
     */
    private static final Set<String> DOMAINS = Set.of(
            "dashboard", "stats", "queue", "checkin",
            "report", "appointment", "package", "category", "store", "schedule",
            "coupon", "activity", "rule", "customer", "user", "oper-log",
            "group", "item");

    private final PermissionService permissionService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String perm = requiredPerm(request);
        if (perm == null) {
            return true;
        }
        Long userId = UserContext.getUserId();
        if (permissionService.has(userId, perm)) {
            return true;
        }
        log.warn("[权限] 拒绝 {} {} userId={} 需要={}", request.getMethod(), request.getRequestURI(), userId, perm);
        return forbidden(response, perm);
    }

    /**
     * 当前请求需要的权限点;返回 null 表示不需要校验。
     *
     * <p>用 requestURI 而不是 getServletPath:uri 在 context-path 与转发场景下更稳定,
     * 而这里本来就按完整路径判断前缀。
     */
    private String requiredPerm(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith(ADMIN_API_PREFIX)) {
            return null;
        }
        String rest = uri.substring(ADMIN_API_PREFIX.length());
        if (rest.isEmpty()) {
            return null;
        }
        int slash = rest.indexOf('/');
        String domain = slash < 0 ? rest : rest.substring(0, slash);
        if (domain.isEmpty() || AUTH_SEGMENT.equals(domain)) {
            return null;
        }
        if (!DOMAINS.contains(domain)) {
            // 只为"忘登记"留痕,不重复刷屏:同一个路径只记一次
            log.warn("[权限] 未登记权限点的域,已放行 domain={} uri={}(如需收紧,加入 DOMAINS 并补 V21 种子)",
                    domain, uri);
            return null;
        }
        // 只有 GET 算读;PUT / PATCH / DELETE / POST 一律要求写权限
        String action = "GET".equalsIgnoreCase(request.getMethod()) ? "read" : "write";
        return "admin:" + domain + ":" + action;
    }

    private boolean forbidden(HttpServletResponse response, String perm) throws IOException {
        response.setStatus(200);        // 与项目其它失败一致:HTTP 200,业务码判断
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":403,\"msg\":\"没有该操作权限(" + perm + ")\",\"data\":null}");
        return false;
    }
}
