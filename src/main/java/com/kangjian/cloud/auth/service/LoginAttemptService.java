package com.kangjian.cloud.auth.service;

import com.kangjian.cloud.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 登录防爆破。
 *   login:fail:{account}   连续失败次数   TTL = 锁定时间
 *   login:lock:{account}   锁定标记       TTL = 锁定时间
 *   login:ip:{ip}          每分钟尝试次数 TTL = 60s
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

    private final StringRedisTemplate redis;

    @Value("${kj.login.max-fail:5}")
    private int maxFail;

    @Value("${kj.login.lock-minutes:10}")
    private long lockMinutes;

    @Value("${kj.login.ip-max-per-minute:20}")
    private int ipMaxPerMinute;

    private String failKey(String a) { return "login:fail:" + a; }
    private String lockKey(String a) { return "login:lock:" + a; }
    private String ipKey(String ip)  { return "login:ip:" + ip; }

    /** ① 按 IP 限流 */
    public void checkIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        String key = ipKey(ip);
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1L) {
            redis.expire(key, Duration.ofMinutes(1));
        }
        if (n != null && n > ipMaxPerMinute) {
            log.warn("[登录] IP 限流触发 ip={} 次数={}", ip, n);
            throw new BizException("操作过于频繁,请稍后再试");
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