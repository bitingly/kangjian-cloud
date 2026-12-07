package com.kangjian.cloud.auth.service;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.ratelimit.RateLimiter;
import com.kangjian.cloud.common.result.RCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 登录防爆破的单元测试。
 *
 * <p>两层保护各钉一条:
 * <ol>
 *   <li>IP 层(入口保护):超限拒绝、Redis 故障时放行 —— 后者是刻意的,
 *       限流挂了不该让所有人都登不进来;</li>
 *   <li>账号层(业务规则):连续失败达到阈值就锁,锁定期内连密码都不校验。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class LoginAttemptServiceTest {

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> valueOps;
    @Mock private RateLimiter rateLimiter;

    @InjectMocks private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "maxFail", 5);
        ReflectionTestUtils.setField(service, "lockMinutes", 10L);
        ReflectionTestUtils.setField(service, "ipMaxPerMinute", 20);
    }

    @Test
    @DisplayName("IP 超限:抛 429 并带出可重试秒数")
    void ipOverLimitThrows429() {
        // 剩 58 秒:要原样告诉用户,而不是一句"稍后再试"
        given(rateLimiter.acquire("login:ip:10.0.0.1", 20, 60))
                .willReturn(new RateLimiter.Decision(false, 21, 58_000, false));

        BizException e = null;
        try {
            service.checkIp("10.0.0.1");
            fail("超限时必须拒绝");
        } catch (BizException ex) {
            e = ex;
        }

        assertThat(e.getMessage()).contains("58 秒");
        assertThat(e.getCode()).isEqualTo(RCode.TOO_MANY_REQUESTS.getCode());
    }

    @Test
    @DisplayName("Redis 故障降级:放行,不能因为限流器坏了把所有人挡在门外")
    void ipDegradedAllows() {
        given(rateLimiter.acquire(anyString(), anyInt(), anyLong()))
                .willReturn(new RateLimiter.Decision(true, -1, 0, true));

        service.checkIp("10.0.0.2");     // 不抛异常即通过
    }

    @Test
    @DisplayName("IP 为空(拿不到来源)时跳过限流,不误伤")
    void blankIpSkips() {
        service.checkIp(null);
        service.checkIp("  ");

        verify(rateLimiter, never()).acquire(anyString(), anyInt(), anyLong());
    }

    @Test
    @DisplayName("账号锁定中:直接拒绝,提示剩余分钟")
    void lockedAccountRejected() {
        given(redis.hasKey("login:lock:admin:root")).willReturn(true);
        given(redis.getExpire("login:lock:admin:root", java.util.concurrent.TimeUnit.MINUTES)).willReturn(7L);

        assertThatThrownBy(() -> service.assertNotLocked("admin:root"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("7 分钟");
    }

    @Test
    @DisplayName("连续失败达到阈值:写锁定标记并清掉失败计数")
    void failsToThresholdLocks() {
        given(redis.opsForValue()).willReturn(valueOps);
        given(valueOps.increment("login:fail:admin:root")).willReturn(5L);   // 正好到 maxFail

        service.onFail("admin:root");

        verify(valueOps).set(eq("login:lock:admin:root"), eq("1"), eq(Duration.ofMinutes(10)));
        // 计数清零:否则解锁后失败次数还在,下一个人输错一次就被再次锁死
        verify(redis).delete("login:fail:admin:root");
    }

    @Test
    @DisplayName("失败但未到阈值:只计数,不锁定")
    void belowThresholdDoesNotLock() {
        given(redis.opsForValue()).willReturn(valueOps);
        given(valueOps.increment("login:fail:admin:root")).willReturn(3L);

        service.onFail("admin:root");

        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }
}
