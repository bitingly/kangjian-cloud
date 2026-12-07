package com.kangjian.cloud.common.ratelimit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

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
 * <p><b>Redis 不可用时放行(fail-open):</b> 限流是保护措施,不是业务前提。
 * 缓存/Redis 挂掉时如果 fail-closed,等于"Redis 一抖全站下单不可用",
 * 比被刷几次严重得多。降级时打 warn,靠监控兜住异常流量。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiter {

    /** key 前缀,和项目其它缓存键保持一致的分域习惯 */
    private static final String PREFIX = "kj:rl:";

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

    /**
     * 尝试取一个令牌(计一次数)。
     *
     * @param bucket        桶名(已包含维度与身份),如 {@code order:create:user:12}
     * @param permits       窗口内允许次数
     * @param windowSeconds 窗口长度(秒)
     */
    public Decision acquire(String bucket, int permits, long windowSeconds) {
        if (bucket == null || bucket.isEmpty() || permits <= 0 || windowSeconds <= 0) {
            // 配置错了就放行:宁可少限一次,也不要因为注解写错把接口全部打死
            return Decision.allow();
        }
        long windowMs = windowSeconds * 1000L;
        String key = PREFIX + bucket;
        try {
            List<?> raw = redis.execute(FIXED_WINDOW, Collections.singletonList(key),
                    String.valueOf(permits), String.valueOf(windowMs));
            if (raw == null || raw.size() < 3) {
                return Decision.allow();
            }
            long allowed = toLong(raw.get(0));
            long current = toLong(raw.get(1));
            long ttl = toLong(raw.get(2));
            return new Decision(allowed == 1, current, ttl, false);
        } catch (Exception e) {
            // Redis 故障 → 放行 + 留痕,由监控发现"限流已失效"
            log.warn("[限流] Redis 不可用,本次放行 key={} err={}", key, e.getMessage());
            return Decision.allow();
        }
    }

    /** Lua 的数字回来可能是 Long / Integer,统一成 long */
    private static long toLong(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 一次判定的结果。
     *
     * @param allowed     是否放行
     * @param current     当前窗口内的累计次数(降级时为 -1)
     * @param retryAfterMs 还需等待多少毫秒才能重试(放行时为 0)
     * @param degraded    是否因 Redis 异常而降级放行(排查用)
     */
    public record Decision(boolean allowed, long current, long retryAfterMs, boolean degraded) {

        static Decision allow() {
            return new Decision(true, -1, 0, true);
        }

        /** 向上取整:剩 1.2 秒要说"2 秒后再试",不能说到 1 秒但试了还是不通 */
        public long retryAfterSeconds() {
            if (retryAfterMs <= 0) {
                return 1;
            }
            return Math.max(1, (retryAfterMs + 999) / 1000);
        }
    }
}
