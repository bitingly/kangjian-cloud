package com.kangjian.cloud.common.ratelimit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;

/**
 * 限流器的单元测试。
 *
 * <p>三个必须验的行为:放行、拒绝、Redis 挂了要放行(而不是把整站打死)。
 */
@ExtendWith(MockitoExtension.class)
class RateLimiterTest {

    @Mock private StringRedisTemplate redis;

    @InjectMocks private RateLimiter limiter;

    @Test
    @DisplayName("窗口内首次请求放行")
    void allowsFirstRequest() {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .willReturn(List.of(1L, 1L, 0L));

        RateLimiter.Decision d = limiter.acquire("order:create:user:1", 5, 60);

        assertThat(d.allowed()).isTrue();
        assertThat(d.current()).isEqualTo(1);
        assertThat(d.degraded()).isFalse();
    }

    @Test
    @DisplayName("超过阈值被拒绝,并给出还需等待的秒数")
    void rejectsOverLimit() {
        // 第 6 次命中 5 次的配额,剩 29.2 秒
        given(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .willReturn(List.of(0L, 6L, 29200L));

        RateLimiter.Decision d = limiter.acquire("order:create:user:1", 5, 60);

        assertThat(d.allowed()).isFalse();
        assertThat(d.current()).isEqualTo(6);
        // 向上取整:29.2 秒要说 30 秒
        assertThat(d.retryAfterSeconds()).isEqualTo(30);
    }

    @Test
    @DisplayName("Redis 故障时放行,不能让限流把整站打成不可用")
    void failsOpenWhenRedisDown() {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .willThrow(new RedisConnectionFailureException("connect refused"));

        RateLimiter.Decision d = limiter.acquire("order:create:user:1", 5, 60);

        assertThat(d.allowed()).isTrue();
        assertThat(d.degraded()).isTrue();
    }

    @Test
    @DisplayName("注解参数写错(permits<=0)时不参与限流,直接放行")
    void ignoresInvalidConfig() {
        RateLimiter.Decision d = limiter.acquire("bad", 0, 60);

        assertThat(d.allowed()).isTrue();
        assertThat(d.degraded()).isTrue();
    }

    @Test
    @DisplayName("剩余时间不足 1 秒也至少提示 1 秒")
    void retryAtLeastOneSecond() {
        RateLimiter.Decision d = new RateLimiter.Decision(false, 10, 300, false);

        assertThat(d.retryAfterSeconds()).isEqualTo(1);
    }
}
