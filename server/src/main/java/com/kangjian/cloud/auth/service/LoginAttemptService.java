package com.kangjian.cloud.auth.service;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.ratelimit.RateLimiter;
import com.kangjian.cloud.common.result.RCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 登录防爆破。
 *   kj:rl:login:ip:{ip}   每分钟尝试次数 TTL = 60s(走 {@link RateLimiter} 的固定窗口)
 *   login:fail:{account}  连续失败次数   TTL = 锁定时间
 *   login:lock:{account}  锁定标记       TTL = 锁定时间
 *
 * <p><b>IP 那一层为什么不用裸 INCR: </b> 计数和设过期是两条命令,中间断一次
 * （进程被杀 / 连接断开 / Redis 抖动）就会留下一个只增不减、永不过期的 key,
 * 那个 IP 从此每次登录都被判超限 —— 而它可能只是公司出口 IP,一批人全登不进来。
 * {@link RateLimiter} 用 Lua 把 INCR + PEXPIRE 合成一次原子调用,顺便还给了
 * "还剩几秒可重试"和 Redis 不可用时 fail-open。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

    /** IP 维度计数桶,前缀由 RateLimiter 统一加 kj:rl: */
    private static final String IP_BUCKET = "login:ip:";

    private final StringRedisTemplate redis;
    private final RateLimiter rateLimiter;

    @Value("${kj.login.max-fail:5}")
    private int maxFail;

    @Value("${kj.login.lock-minutes:10}")
    private long lockMinutes;

    /**
     * 每个 IP 每分钟允许的登录尝试次数。
     * 注意这是「入口保护」——成功失败都计数。办公网 NAT 后面多个管理员共用一个出口 IP 时,
     * 按实际人数调大(java -D 或环境变量 KJ_LOGIN_IP_MAX_PER_MINUTE)。
     */
    @Value("${kj.login.ip-max-per-minute:20}")
    private int ipMaxPerMinute;

    private String failKey(String a) { return "login:fail:" + a; }
    private String lockKey(String a) { return "login:lock:" + a; }

    /** ① 按 IP 限流(原子计数;Redis 故障时由 RateLimiter 放行) */
    public void checkIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        RateLimiter.Decision d = rateLimiter.acquire(IP_BUCKET + ip, ipMaxPerMinute, 60);
        if (d.degraded()) {
            // 降级放行已经在 RateLimiter 里打了 warn,这里补一条业务视角的痕迹:
            //   登录入口的 IP 保护此刻是失效的,排查"为什么被刷"时要知道这一点
            log.warn("[登录] IP 限流降级放行 ip={}", ip);
            return;
        }
        if (!d.allowed()) {
            log.warn("[登录] IP 限流触发 ip={} 次数={}", ip, d.current());
            // 429 而不是 400:前端/网关要能区分「参数写错了」和「你太快了」,
            //   和接口限流(@RateLimit)保持同一个码,统计时不必再分两种口径。
            throw new BizException(RCode.TOO_MANY_REQUESTS.getCode(),
                    "操作过于频繁,请 " + d.retryAfterSeconds() + " 秒后再试");
        }
    }

    /** ② 账号是否被锁 */
    public void assertNotLocked(String account) {
        String key = lockKey(account);
        if (Boolean.TRUE.equals(redis.hasKey(key))) {
            Long ttl = redis.getExpire(key, TimeUnit.MINUTES);
            long wait = (ttl == null || ttl <= 0) ? lockMinutes : ttl;
            throw new BizException("账号已锁定,请 " + wait + " 分钟后再试");
        }
    }

    /** ③ 登录失败:计数,达到阈值锁定 */
    public void onFail(String account) {
        String k = failKey(account);
        Long n = redis.opsForValue().increment(k);
        if (n != null && n == 1L) {
            redis.expire(k, Duration.ofMinutes(lockMinutes));
        }
        if (n != null && n >= maxFail) {
            redis.opsForValue().set(lockKey(account), "1", Duration.ofMinutes(lockMinutes));
            redis.delete(k);
            log.warn("[登录] 账号锁定 account={} 失败次数={}", account, n);
        }
    }

    /** ④ 登录成功:清空计数 */
    public void onSuccess(String account) {
        redis.delete(failKey(account));
    }
}