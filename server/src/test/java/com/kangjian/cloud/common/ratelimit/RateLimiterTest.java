package com.kangjian.cloud.common.ratelimit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;

/**
 * 限流器的单元测试。
 *
 * <p>覆盖 Redis 判定和不可用时的实例内保护。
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
        assertThat(d.source()).isEqualTo(RateLimiter.Source.REDIS);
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
    @DisplayName("Redis 故障时按原桶隔离并执行本地配额")
    void enforcesSeparateBucketsWhenRedisIsDown() {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .willThrow(new RedisConnectionFailureException("connect refused"));

        RateLimiter.Decision first = limiter.acquire("order:create:user:1", 1, 60);
        RateLimiter.Decision rejected = limiter.acquire("order:create:user:1", 1, 60);
        RateLimiter.Decision otherUser = limiter.acquire("order:create:user:2", 1, 60);

        assertThat(first.allowed()).isTrue();
        assertThat(first.current()).isEqualTo(1);
        assertThat(first.source()).isEqualTo(RateLimiter.Source.LOCAL);
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.degraded()).isFalse(); // Legacy callers bypass enforcement when this is true.
        assertThat(rejected.source()).isEqualTo(RateLimiter.Source.LOCAL);
        assertThat(rejected.current()).isEqualTo(2);
        assertThat(rejected.retryAfterMs()).isBetween(1L, 60_000L);
        assertThat(otherUser.allowed()).isTrue();
        assertThat(otherUser.current()).isEqualTo(1);
    }

    @ParameterizedTest
    @MethodSource("deficientReplies")
    void deficientRedisRepliesShareTheFallbackCounter(List<?> reply) {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .willReturn(reply)
                .willThrow(new RedisConnectionFailureException("connect refused"))
                .willReturn(reply);

        assertThat(limiter.acquire("login:ip:10.0.0.1", 2, 60).allowed()).isTrue();
        assertThat(limiter.acquire("login:ip:10.0.0.1", 2, 60).allowed()).isTrue();
        RateLimiter.Decision rejected = limiter.acquire("login:ip:10.0.0.1", 2, 60);
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.current()).isEqualTo(3);
    }

    private static Stream<List<?>> deficientReplies() {
        return Stream.of(null, List.of(), List.of(1L, 1L), List.of(1L, 1L, 0L, 0L),
                List.of(1L, "not-a-count", 0L), Arrays.asList(1L, null, 0L),
                List.of(1.5, 1L, 0L), List.of(2L, 1L, 0L), List.of(1L, 0L, 0L),
                List.of(1L, 3L, 0L), List.of(1L, 1L, 5L), List.of(0L, 3L, -1L));
    }

    @Test
    void rejectsNewBucketsAtCapacityWithoutEvictingActiveCounters() {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any())).willReturn(null);

        for (int i = 0; i < 4096; i++) {
            assertThat(limiter.acquire("order:create:user:" + i, 1, 60).allowed()).isTrue();
        }

        RateLimiter.Decision overflow = limiter.acquire("order:create:user:4096", 1, 60);
        assertThat(overflow.allowed()).isFalse();
        assertThat(overflow.degraded()).isFalse();
        assertThat(overflow.retryAfterMs()).isBetween(1L, 60_000L);
        assertThat(limiter.acquire("order:create:user:0", 1, 60).current()).isEqualTo(2);
    }

    @Test
    void redisRecoveryImmediatelyRestoresTheSharedDecision() {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .willReturn(null, null, List.of(1L, 1L, 0L), List.of(0L, 2L, 59_000L));

        String bucket = "report:export:global:all";
        assertThat(limiter.acquire(bucket, 1, 60).allowed()).isTrue();
        assertThat(limiter.acquire(bucket, 1, 60).allowed()).isFalse();
        RateLimiter.Decision restored = limiter.acquire(bucket, 1, 60);
        assertThat(restored.allowed()).isTrue();
        assertThat(restored.source()).isEqualTo(RateLimiter.Source.REDIS);
        assertThat(limiter.acquire(bucket, 1, 60).retryAfterMs()).isEqualTo(59_000);
    }

    @Test
    void globalBucketHasASeparateFallbackQuotaPerInstance() {
        given(redis.execute(any(RedisScript.class), anyList(), any(), any())).willReturn(null);
        RateLimiter otherInstance = new RateLimiter(redis);
        String bucket = "report:export:global:all";

        assertThat(limiter.acquire(bucket, 1, 60).allowed()).isTrue();
        assertThat(limiter.acquire(bucket, 1, 60).allowed()).isFalse();
        RateLimiter.Decision independent = otherInstance.acquire(bucket, 1, 60);
        assertThat(independent.allowed()).isTrue();
        assertThat(independent.source()).isEqualTo(RateLimiter.Source.LOCAL);
    }

    @Test
    void expiredWindowsReleaseCapacityWithoutExtendingOnDenial() {
        AtomicLong elapsedMillis = new AtomicLong();
        LocalFixedWindow fallback = new LocalFixedWindow(elapsedMillis::get);
        for (int i = 0; i < 4095; i++) {
            assertThat(fallback.acquire("bucket:" + i, 1, 60_000).allowed()).isTrue();
        }
        assertThat(fallback.acquire("short", 1, 1000).allowed()).isTrue();

        elapsedMillis.set(900);
        assertThat(fallback.acquire("short", 1, 1000).retryAfterMs()).isEqualTo(100);
        assertThat(fallback.acquire("other", 1, 60_000).retryAfterMs()).isEqualTo(100);

        elapsedMillis.set(1000);
        assertThat(fallback.acquire("other", 1, 60_000).allowed()).isTrue();
        assertThat(fallback.acquire("bucket:0", 1, 60_000).allowed()).isFalse();

        elapsedMillis.set(60_000);
        RateLimiter.Decision reset = fallback.acquire("bucket:0", 1, 60_000);
        assertThat(reset.allowed()).isTrue();
        assertThat(reset.current()).isEqualTo(1);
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
