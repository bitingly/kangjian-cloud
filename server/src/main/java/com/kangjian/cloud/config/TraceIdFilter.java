package com.kangjian.cloud.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 给每个请求分配一个 traceId 写进 MDC,日志格式里打出来。
 *
 * <p>解决什么问题:一次请求会打出十几条日志(拦截器、service、mapper、异常处理器),
 * 高并发下它们在日志文件里是交错的。没有 traceId 就只能靠时间戳猜哪几条属于同一次请求 ——
 * 排查"用户说付了钱但订单还是待支付"这类问题时基本无从下手。
 *
 * <p>为什么优先级要最高(HIGHEST_PRECEDENCE):必须比鉴权拦截器、限流切面、异常处理器都早执行,
 * 否则它们打的日志就没有 traceId。
 *
 * <p>为什么回写响应头:前端报错时把这个值报给后端,直接就能捞出这次请求的全部日志,
 * 不用再问"你大概是几点几分点的"。
 *
 * <p>为什么对传入的 header 做格式校验:traceId 会原样打进日志文件。
 * 不校验的话,攻击者在 X-Trace-Id 里塞换行符就能伪造日志行(日志注入),
 * 或者塞一段超长字符串把日志撑爆。所以只接受 8~64 位的字母数字和连字符。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** MDC 里的 key,和 logback 格式里的 %X{traceId} 对应 */
    public static final String TRACE_ID = "traceId";

    /** 请求/响应头名:网关透传用同一个名字 */
    public static final String HEADER = "X-Trace-Id";

    /** 合法 traceId:8~64 位字母数字连字符,不含换行、空格等日志注入字符 */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9\\-]{8,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        // 网关传了就复用(全链路同一个 id);没传或格式不合法就自己生成,绝不把脏值写进日志
        String traceId = (incoming != null && SAFE_TRACE_ID.matcher(incoming).matches())
                ? incoming
                : UUID.randomUUID().toString().replace("-", "");

        MDC.put(TRACE_ID, traceId);
        response.setHeader(HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 必须清:Tomcat 线程是复用的,不清的话下一个请求会接着用上一个请求的 traceId
            MDC.remove(TRACE_ID);
        }
    }
}
