package com.kangjian.cloud.common.ratelimit;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.security.UserContext;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 限流切面的行为测试。
 *
 * <p>重点验两件容易搞错的事:
 * <ol>
 *   <li>超限要抛 429 并<b>短路</b> —— 业务方法一次都不能被调用;</li>
 *   <li>桶名要带上维度与身份 —— 否则所有人共用一个桶,变成全局限流。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class RateLimitAspectTest {

    @Mock private RateLimiter rateLimiter;

    @InjectMocks private RateLimitAspect aspect;

    @AfterEach
    void cleanup() {
        UserContext.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("未超限:正常进入业务方法")
    void passesWhenAllowed() throws Throwable {
        UserContext.set(12L, "customer");
        given(rateLimiter.acquire(anyString(), anyInt(), anyLong()))
                .willReturn(new RateLimiter.Decision(true, 1, 0, false));

        ProceedingJoinPoint pjp = joinPoint("createOrder", new Object[]{}, "下单成功");

        assertThat(aspect.around(pjp)).isEqualTo("下单成功");
        verify(pjp).proceed();
    }

    @Test
    @DisplayName("超限:抛 429 且业务方法不被执行")
    void rejectsAndShortCircuits() throws Throwable {
        UserContext.set(12L, "customer");
        given(rateLimiter.acquire(anyString(), anyInt(), anyLong()))
                .willReturn(new RateLimiter.Decision(false, 6, 29900, false));

        ProceedingJoinPoint pjp = joinPoint("createOrder", new Object[]{}, "下单成功");

        BizException ex = catchThrowableOfType(() -> aspect.around(pjp), BizException.class);
        assertThat(ex).isNotNull();
        assertThat(ex.getCode()).isEqualTo(429);
        assertThat(ex.getMessage()).contains("30 秒");

        // 关键:被限流的请求绝不能进业务(否则照样扣库存/生成订单)
        verify(pjp, never()).proceed();
    }

    @Test
    @DisplayName("USER 维度用登录用户 id 拼桶名,不同用户互不影响")
    void bucketUsesUserId() throws Throwable {
        UserContext.set(12L, "customer");
        given(rateLimiter.acquire(anyString(), anyInt(), anyLong()))
                .willReturn(new RateLimiter.Decision(true, 1, 0, false));

        aspect.around(joinPoint("createOrder", new Object[]{}, "ok"));

        assertThat(capturedBucket()).isEqualTo("order:create:user:12");
    }

    @Test
    void longEndpointKeyKeepsAuthenticatedUsersIsolatedDuringOutage() throws Throwable {
        // An unstubbed Redis template returns no script result.
        RateLimitAspect realAspect = new RateLimitAspect(new RateLimiter(mock(StringRedisTemplate.class)));
        UserContext.set(12L, "customer");
        prepareRequest("10.1.2.3");
        assertThat(realAspect.around(joinPoint("longKeyEndpoint", new Object[]{}, "ok"))).isEqualTo("ok");

        prepareRequest("10.9.9.9");
        ProceedingJoinPoint rejected = joinPoint("longKeyEndpoint", new Object[]{}, "ok");
        BizException ex = catchThrowableOfType(() -> realAspect.around(rejected), BizException.class);
        assertThat(ex).isNotNull();
        assertThat(ex.getCode()).isEqualTo(429);
        verify(rejected, never()).proceed();

        UserContext.set(13L, "customer");
        assertThat(realAspect.around(joinPoint("longKeyEndpoint", new Object[]{}, "ok"))).isEqualTo("ok");
    }

    @Test
    @DisplayName("未登录时 USER 维度降级为 IP,不会所有人共用一个桶")
    void bucketFallsBackToIp() throws Throwable {
        prepareRequest("10.1.2.3");
        given(rateLimiter.acquire(anyString(), anyInt(), anyLong()))
                .willReturn(new RateLimiter.Decision(true, 1, 0, false));

        aspect.around(joinPoint("createOrder", new Object[]{}, "ok"));

        assertThat(capturedBucket()).isEqualTo("order:create:user:ip-10.1.2.3");
    }

    @Test
    @DisplayName("IP 维度直接按来源 IP 拼桶名")
    void bucketUsesIpDimension() throws Throwable {
        prepareRequest("10.9.9.9");
        given(rateLimiter.acquire(anyString(), anyInt(), anyLong()))
                .willReturn(new RateLimiter.Decision(true, 1, 0, false));

        aspect.around(joinPoint("sendCode", new Object[]{}, "ok"));

        assertThat(capturedBucket()).isEqualTo("sms:send:ip:10.9.9.9");
    }

    /* ==================== 脚手架 ==================== */

    private String capturedBucket() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(rateLimiter).acquire(captor.capture(), anyInt(), anyLong());
        return captor.getValue();
    }

    private static void prepareRequest(String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddr);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static ProceedingJoinPoint joinPoint(String methodName, Object[] args, Object result)
            throws Throwable {
        Method method = Sample.class.getDeclaredMethod(methodName);
        // 用 lenient:key 写死的样本方法不会去读类名,严格模式下会报 UnnecessaryStubbing
        MethodSignature signature = mock(MethodSignature.class);
        lenient().when(signature.getMethod()).thenReturn(method);
        lenient().when(signature.getDeclaringType()).thenReturn((Class) Sample.class);
        lenient().when(signature.getName()).thenReturn(methodName);

        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        lenient().when(pjp.getSignature()).thenReturn(signature);
        lenient().when(pjp.proceed()).thenReturn(result);
        return pjp;
    }

    /** 两个样本方法:一个按用户限流,一个按 IP 限流 */
    static class Sample {

        @RateLimit(key = "order:create", permits = 5, window = 60)
        public Object createOrder() {
            return "ok";
        }

        @RateLimit(key = "sms:send", permits = 3, window = 60, dimension = RateLimitDimension.IP)
        public Object sendCode() {
            return "ok";
        }

        @RateLimit(key = "order:create:long-endpoint-name-that-would-have-truncated-the-authenticated-user-id",
                permits = 1)
        public Object longKeyEndpoint() {
            return "ok";
        }
    }
}
