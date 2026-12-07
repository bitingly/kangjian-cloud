package com.kangjian.cloud.common.ratelimit;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.RCode;
import com.kangjian.cloud.common.util.ClientIpUtil;
import com.kangjian.cloud.security.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 限流切面:在标了 {@link RateLimit} 的方法进入业务代码之前先计一次数。
 *
 * <p><b>为什么是 AOP 而不是拦截器:</b> 阈值与维度写在方法注解上,
 * 切面能直接读到;放拦截器里就得维护一张「路径 → 阈值」的映射表,
 * 接口改个路径、映射没跟着改,限流就会静默失效。注解跟着方法走,不会漂。
 *
 * <p><b>{@code @Order} 排在很前面:</b> 被限流拒绝的请求不应该继续往下走 ——
 * 既不该进业务事务,也不该在操作日志里留下一条"用户试图下单"的噪音。
 *
 * <p><b>USER 维度取不到用户时自动降级为 IP:</b> 正常登录后不会有这种情况,
 * 但如果某天接口被误配成"USER 维度 + 免登录路径",至少还能按来源 IP 限住,
 * 而不是让所有人共享一个桶(token 为 null 时 key 会变成同一个)。
 */
@Slf4j
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 200)
@RequiredArgsConstructor
public class RateLimitAspect {

    /** key 里不要塞太长的类名:Redis key 也是要人看的 */
    private static final int MAX_KEY = 80;

    private final RateLimiter rateLimiter;

    @Around("@annotation(com.kangjian.cloud.common.ratelimit.RateLimit)")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        MethodSignature signature = (MethodSignature) pjp.getSignature();
        RateLimit ann = AnnotatedElementUtils.findMergedAnnotation(signature.getMethod(), RateLimit.class);
        if (ann == null) {
            return pjp.proceed();
        }

        String bucket = bucketOf(ann, signature);
        RateLimiter.Decision decision = rateLimiter.acquire(bucket, ann.permits(), ann.window());

        if (!decision.allowed()) {
            long seconds = decision.retryAfterSeconds();
            String msg = StringUtils.hasText(ann.message())
                    ? ann.message()
                    : "操作过于频繁,请 " + seconds + " 秒后再试";
            log.warn("[限流] 拒绝 bucket={} permits={}/{}s 当前={} 等待={}s",
                    bucket, ann.permits(), ann.window(), decision.current(), seconds);
            // 429 而不是 400:前端要能区分"参数错了"和"你太快了"
            throw new BizException(RCode.TOO_MANY_REQUESTS.getCode(), msg);
        }
        return pjp.proceed();
    }

    /** 桶名 = 业务名 : 维度 : 身份 —— 三个维度互不干扰,改阈值也不影响已有计数 */
    private String bucketOf(RateLimit ann, MethodSignature signature) {
        String name = StringUtils.hasText(ann.key())
                ? ann.key()
                : signature.getDeclaringType().getSimpleName() + "#" + signature.getName();
        String identity = identityOf(ann.dimension());
        String bucket = name + ":" + ann.dimension().name().toLowerCase() + ":" + identity;
        return bucket.length() <= MAX_KEY ? bucket : bucket.substring(0, MAX_KEY);
    }

    private String identityOf(RateLimitDimension dimension) {
        if (dimension == RateLimitDimension.GLOBAL) {
            return "all";
        }
        if (dimension == RateLimitDimension.USER) {
            Long userId = UserContext.getUserId();
            if (userId != null) {
                return String.valueOf(userId);
            }
            // 没登录 → 退回 IP,避免所有未登录请求共用 "user:null" 一个桶
            return "ip-" + clientIp();
        }
        return clientIp();
    }

    private static String clientIp() {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            // 非 HTTP 调用(内部任务)不该被打死,用固定身份,等于全局限流
            return "internal";
        }
        String ip = ClientIpUtil.resolve(request);
        return StringUtils.hasText(ip) ? ip : "unknown";
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            return servletAttrs.getRequest();
        }
        return null;
    }
}
