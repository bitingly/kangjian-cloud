package com.kangjian.cloud.common.ratelimit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 固定窗口限流器(Redis 实现)。
 *
 * <p><b>为什么用固定窗口而不是令牌桶:</b> 这里要挡的是"脚本一分钟刷几百次下单",
 * 不是"平均速率精确到毫秒"。固定窗口只要一次 INCR,单条命令、无状态、
 * 多实例天然共享;令牌桶要存桶容量与上次补充时间,实现和排查都更重。
 * 固定窗口的代价是边界效应(59 秒与 61 秒各打满一次配额),对本项目量级无所谓。
 *
 * <p><b>INCR + PEXPIRE 必须原子:</b> 分两次发命令,进程在中间挂掉就会留下一个
 * 永远递增、永不过期的 key —— 那个用户从此被永久限流。所以写成 Lua,
 * 由 Redis 单线程保证"计数 + 首次设过期"要么都成、要么都不成。
 *
 * <p><b>Redis 不可用时使用实例内固定窗口:</b> 保持原桶和阈值,但计数不会跨实例共享,
 * 不会与 Redis 计数合并。恢复后立即采用 Redis 判定。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiter {

    /** key 前缀,和项目其它缓存键保持一致的分域习惯 */
    private static final String PREFIX = "kj:rl:";
    private static final int MAX_BUCKET_LENGTH = 80;
    private static final long WARN_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);

    /**
     * 固定窗口计数。
     * KEYS[1] = 桶 key;ARGV[1] = 允许次数;ARGV[2] = 窗口毫秒。
     * 返回 {是否放行, 当前计数, 剩余毫秒}
     */
    private static final DefaultRedisScript<List> FIXED_WINDOW;

    static {
        FIXED_WINDOW = new DefaultRedisScript<>();
        FIXED_WINDOW.setResultType(List.class);
        FIXED_WINDOW.setScriptText(
                "local current = redis.call('INCR', KEYS[1])\n" +
                        "if current == 1 then\n" +
                        "  redis.call('PEXPIRE', KEYS[1], ARGV[2])\n" +
                        "end\n" +
                        "if current > tonumber(ARGV[1]) then\n" +
                        "  local ttl = redis.call('PTTL', KEYS[1])\n" +
                        "  if ttl < 0 then\n" +
                        "    redis.call('PEXPIRE', KEYS[1], ARGV[2])\n" +
                        "    ttl = tonumber(ARGV[2])\n" +
                        "  end\n" +
                        "  return {0, current, ttl}\n" +
                        "end\n" +
                        "return {1, current, 0}");
    }

    private final StringRedisTemplate redis;
    private final LocalFixedWindow fallback = new LocalFixedWindow();
    private final AtomicLong lastWarning = new AtomicLong(System.nanoTime() - WARN_INTERVAL_NANOS);

    /**
     * 尝试取一个令牌(计一次数)。
     *
     * @param bucket        桶名(已包含维度与身份),如 {@code order:create:user:12}
     * @param permits       窗口内允许次数
     * @param windowSeconds 窗口长度(秒)
     */
    public Decision acquire(String bucket, int permits, long windowSeconds) {
        if (bucket == null || bucket.isEmpty() || permits <= 0
                || windowSeconds <= 0 || windowSeconds > Long.MAX_VALUE / 1000L) {
            // 配置错了就放行:宁可少限一次,也不要因为注解写错把接口全部打死
            return new Decision(true, -1, 0, Source.BYPASSED);
        }
        long windowMs = windowSeconds * 1000L;
        String key = PREFIX + boundedBucket(bucket);
        try {
            List<?> raw = redis.execute(FIXED_WINDOW, Collections.singletonList(key),
                    String.valueOf(permits), String.valueOf(windowMs));
            return redisDecision(raw, permits);
        } catch (RuntimeException e) {
            warnAboutFallback(e);
            return fallback.acquire(key, permits, windowMs);
        }
    }

    private static Decision redisDecision(List<?> raw, int permits) {
        if (raw == null || raw.size() != 3) {
            throw new IllegalArgumentException("Invalid fixed-window reply length");
        }
        long flag = scriptInteger(raw.get(0));
        long current = scriptInteger(raw.get(1));
        long ttl = scriptInteger(raw.get(2));
        boolean allowed = flag == 1;
        if ((flag != 0 && flag != 1) || current <= 0 || ttl < 0
                || allowed != (current <= permits) || (allowed && ttl != 0)) {
            throw new IllegalArgumentException("Invalid fixed-window reply values");
        }
        return new Decision(allowed, current, ttl, Source.REDIS);
    }

    private static long scriptInteger(Object value) {
        if (value instanceof Long || value instanceof Integer) {
            return ((Number) value).longValue();
        }
        if (value instanceof String text) {
            return Long.parseLong(text);
        }
        throw new IllegalArgumentException("Invalid fixed-window reply type");
    }

    private void warnAboutFallback(RuntimeException failure) {
        long now = System.nanoTime();
        long previous = lastWarning.get();
        if (now - previous >= WARN_INTERVAL_NANOS && lastWarning.compareAndSet(previous, now)) {
            log.warn("[限流] Redis 判定不可用,使用实例内配额 err={}", failure.getClass().getSimpleName());
        }
    }

    /** 保留常用 Redis 键格式。超长时对整个桶做摘要,保留末尾身份的区分度。 */
    static String boundedBucket(String bucket) {
        if (bucket.length() <= MAX_BUCKET_LENGTH && !bucket.startsWith("sha256:")) {
            return bucket;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bucket.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public enum Source {
        REDIS, LOCAL, BYPASSED
    }

    /**
     * 一次判定的结果。
     *
     * @param allowed     是否放行
     * @param current     当前窗口内的累计次数(没有分配计数器时为 -1)
     * @param retryAfterMs 还需等待多少毫秒才能重试(放行时为 0)
     * @param source      判定来源,LOCAL 只包含当前进程的计数
     */
    public record Decision(boolean allowed, long current, long retryAfterMs, Source source) {

        public Decision(boolean allowed, long current, long retryAfterMs, boolean degraded) {
            this(allowed, current, retryAfterMs, degraded ? Source.BYPASSED : Source.REDIS);
        }

        /** 兼容把降级标记当成跳过限流的调用方。本地判定仍然执行限流。 */
        public boolean degraded() {
            return source == Source.BYPASSED;
        }

        /** 向上取整:剩 1.2 秒要说"2 秒后再试",不能说到 1 秒但试了还是不通 */
        public long retryAfterSeconds() {
            if (retryAfterMs <= 0) {
                return 1;
            }
            return (retryAfterMs - 1) / 1000 + 1;
        }
    }
}
