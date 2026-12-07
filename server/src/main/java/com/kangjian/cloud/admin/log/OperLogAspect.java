package com.kangjian.cloud.admin.log;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kangjian.cloud.admin.entity.DeptEntity;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import com.kangjian.cloud.admin.registry.AdminCrudRegistry;
import com.kangjian.cloud.common.util.ClientIpUtil;
import com.kangjian.cloud.security.UserContext;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;

/**
 * 操作日志切面:只在标了 {@link OperLog} 的方法上生效。
 *
 * <p><b>写在 finally 里,失败也记:</b> 一次"删除套餐"因外键约束失败,
 * 恰恰是最需要被追溯的操作;如果只记成功的,审计表里永远看不到有人在反复尝试删数据。
 *
 * <p><b>操作人从 UserContext 取,不是从参数取:</b> 参数里的 userId 可以是前端伪造的,
 * 而 UserContext 是 AuthInterceptor 解析 JWT 之后写进去的,是本次请求唯一可信的身份来源。
 *
 * <p><b>切点在 Controller 而不是 Service:</b>
 * <ul>
 *   <li>能拿到真实的 URI / IP / HTTP 方法 —— Service 层只有业务参数;</li>
 *   <li>Controller 返回时内层事务已提交,"日志表记成功 ⇔ 业务真的成功"这一条才成立。</li>
 * </ul>
 *
 * <p><b>本切面自己的异常一律吞掉:</b> 日志是旁路能力,不能因为日志写失败
 * 把一次正常的业务操作变成 500(见 {@link OperLogService#record})。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperLogAspect {

    /** method 列 varchar(200) */
    private static final int MAX_METHOD = 200;

    private final OperLogService operLogService;
    private final AdminCrudRegistry registry;
    private final SysUserMapper sysUserMapper;
    private final DeptMapper deptMapper;
    private final ObjectMapper objectMapper;

    @Around("@annotation(com.kangjian.cloud.admin.log.OperLog)")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        MethodSignature signature = (MethodSignature) pjp.getSignature();
        OperLog ann = AnnotatedElementUtils.findMergedAnnotation(signature.getMethod(), OperLog.class);
        if (ann == null) {
            // 理论上不会走到:切点就是按这个注解匹配的。留着防止注解加在桥接方法上时漏判
            return pjp.proceed();
        }

        long start = System.currentTimeMillis();
        Throwable error = null;
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            try {
                write(pjp, signature, ann, System.currentTimeMillis() - start, error);
            } catch (Exception e) {
                // 组装日志时自己出问题(比如查操作人失败)也不能影响业务返回
                log.error("[操作日志] 组装失败 uri={} err={}", requestUri(), e.getMessage());
            }
        }
    }

    /* ==================== 组装 ==================== */

    private void write(ProceedingJoinPoint pjp, MethodSignature signature, OperLog ann,
                       long costMs, Throwable error) {
        HttpServletRequest request = currentRequest();

        OperLogEntity entity = new OperLogEntity();
        entity.setTitle(resolveTitle(ann, request));
        entity.setBusinessType(ann.type().code());
        entity.setMethod(methodName(signature));
        entity.setRequestMethod(request == null ? null : request.getMethod());
        entity.setRequestUri(request == null ? null : request.getRequestURI());
        entity.setIp(request == null ? null : ClientIpUtil.resolve(request));

        Long userId = UserContext.getUserId();
        entity.setOperId(userId);
        fillOperator(entity, userId);

        entity.setParams(params(ann, pjp.getArgs()));
        entity.setStatus(error == null ? 1 : 0);
        entity.setErrorMsg(error == null ? null : errorText(error));
        entity.setCostMs((int) Math.min(costMs, Integer.MAX_VALUE));
        entity.setCreateTime(LocalDateTime.now());

        operLogService.record(entity);
    }

    /**
     * 标题:注解写死优先;没写就按 URI 里的 {domain} 反查 Handler 的中文名。
     * <p>通用 CRUD 的 12 个域共用三个写接口,靠这条自动得到各自的标题。
     */
    private String resolveTitle(OperLog ann, HttpServletRequest request) {
        if (StringUtils.hasText(ann.title())) {
            return fit(ann.title(), 100);
        }
        String domain = domainOf(request == null ? null : request.getRequestURI());
        if (domain != null) {
            try {
                return fit(registry.get(domain).displayName(), 100);
            } catch (Exception e) {
                // 未知域(比如 oper-log 本身):退回用路径段,不要因为取不到中文名就不记
                return fit(domain, 100);
            }
        }
        return "管理端";
    }

    /** /api/admin/package/12 → package */
    private static String domainOf(String uri) {
        if (uri == null || !uri.startsWith("/api/admin/")) {
            return null;
        }
        String rest = uri.substring("/api/admin/".length());
        if (rest.isEmpty()) {
            return null;
        }
        int slash = rest.indexOf('/');
        String domain = slash < 0 ? rest : rest.substring(0, slash);
        if (domain.isEmpty() || "auth".equals(domain)) {
            return null;
        }
        return domain;
    }

    /** 操作人姓名与部门:查不到就留空,不让一次查库失败挡住审计记录 */
    private void fillOperator(OperLogEntity entity, Long userId) {
        if (userId == null) {
            return;
        }
        try {
            SysUser user = sysUserMapper.selectById(userId);
            if (user == null) {
                return;
            }
            entity.setOperName(StringUtils.hasText(user.getRealName())
                    ? user.getRealName() : user.getUsername());
            if (user.getDeptId() != null) {
                DeptEntity dept = deptMapper.selectById(user.getDeptId());
                if (dept != null) {
                    entity.setDeptName(dept.getName());
                }
            }
        } catch (Exception e) {
            log.warn("[操作日志] 查询操作人失败 userId={} err={}", userId, e.getMessage());
        }
    }

    /** 参数:上传类接口只记文件,避免把 MultipartFile 序列化成一堆无意义字段 */
    private String params(OperLog ann, Object[] args) {
        if (!ann.saveParams()) {
            for (Object arg : args) {
                if (arg instanceof MultipartFile file) {
                    return OperLogSanitizer.truncate(
                            "file:" + file.getOriginalFilename() + "(" + file.getSize() + "B)");
                }
            }
        }
        return OperLogSanitizer.toJson(args, objectMapper, ann.saveParams());
    }

    private static String methodName(MethodSignature signature) {
        return fit(signature.getDeclaringType().getSimpleName() + "#" + signature.getName(), MAX_METHOD);
    }

    /** 异常信息:NPE 这类没有 message 的,退化成类名,别存一个 null 让人猜 */
    private static String errorText(Throwable error) {
        String msg = error.getMessage();
        String text = StringUtils.hasText(msg) ? msg : error.getClass().getSimpleName();
        return OperLogSanitizer.truncateError(text);
    }

    private static String fit(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            return servletAttrs.getRequest();
        }
        return null;
    }

    private static String requestUri() {
        HttpServletRequest request = currentRequest();
        return request == null ? null : request.getRequestURI();
    }
}
