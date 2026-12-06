package com.kangjian.cloud.auth.service;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.util.MaskUtil;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 邮箱验证码服务(Redis 版,生产化)。
 *   email-code:code:{email}      验证码       TTL = kj.email-code.ttl-seconds
 *   email-code:attempts:{email}  错误次数     TTL 同验证码
 *   email-code:cooldown:{email}  发送限频     TTL = kj.email-code.cooldown-seconds
 *   email-code:verified:{email}  验证通行证   TTL = 10 分钟(验证码正确后发放,
 *
 * 校验用 Lua 保证"取码-计数-比对-消费"原子,杜绝并发重放。
 * 邮件发给【用户自己填写的邮箱】。
 *
 * 注:本类原名 SmsCodeService,早期计划走短信通道,后改为邮件通道;现名与实现一致。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailCodeService {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** KEYS[1]=code KEYS[2]=attempts;ARGV[1]=输入 ARGV[2]=ttl ARGV[3]=最大次数;返回 1/0/-1/-2 */
    private static final DefaultRedisScript<Long> VERIFY_SCRIPT;

    static {
        VERIFY_SCRIPT = new DefaultRedisScript<>();
        VERIFY_SCRIPT.setResultType(Long.class);
        VERIFY_SCRIPT.setScriptText(
                "local code = redis.call('GET', KEYS[1])\n" +
                "if not code then return -1 end\n" +
                "local n = redis.call('INCR', KEYS[2])\n" +
                "if n == 1 then redis.call('EXPIRE', KEYS[2], ARGV[2]) end\n" +
                "if n > tonumber(ARGV[3]) then\n" +
                "  redis.call('DEL', KEYS[1])\n" +
                "  redis.call('DEL', KEYS[2])\n" +
                "  return -2\n" +
                "end\n" +
                "if code == ARGV[1] then\n" +
                "  redis.call('DEL', KEYS[1])\n" +
                "  redis.call('DEL', KEYS[2])\n" +
                "  return 1\n" +
                "end\n" +
                "return 0");
    }

    private final StringRedisTemplate redis;
    /** 异步发信(独立 Bean,保证 @Async 代理生效) */
    private final MailService mailService;
    private final Environment environment;

    @Value("${kj.email-code.ttl-seconds:300}")
    private long ttlSeconds;

    @Value("${kj.email-code.cooldown-seconds:60}")
    private long cooldownSeconds;

    @Value("${kj.email-code.max-attempts:5}")
    private int maxAttempts;

    /**
     * 同一 IP 每分钟最多发几次验证码。
     * <p>邮箱维度的 cooldown 挡不住「换邮箱遍历」:攻击者每换一个收件地址就能再发一封,
     * 结果是任意邮箱被轰炸、SMTP 配额被打爆(QQ 邮箱日限几百封会直接封号)。
     * 所以发送入口必须再按 IP 兜一层。
     */
    @Value("${kj.email-code.ip-max-per-minute:10}")
    private int ipMaxPerMinute;

    @Value("${spring.mail.username:}")
    private String smtpUser;

    @PostConstruct
    public void checkMailConfig() {
        if (environment.acceptsProfiles(Profiles.of("prod")) && !mailEnabled()) {
            throw new IllegalStateException("生产环境必须配置 SMTP_USER / SMTP_PASS");
        }
    }

    private static String codeKey(String t)     { return "email-code:code:" + t; }//验证码
    private static String attemptsKey(String t) { return "email-code:attempts:" + t; }//错误次数
    private static String cooldownKey(String t) { return "email-code:cooldown:" + t; }//发送限频
    private static String verifiedKey(String t) { return "email-code:verified:" + t; }//验证通行证

    /**
     * 验证通行证有效期。
     * 验证码是【一次性】的(校验成功即 DEL),如果随后查重失败(用户名被占),
     *   用户改个用户名再交就会撞"请先获取验证码",被迫重新收邮件。
     *   所以验证通过后换发一张短期通行证,后续注册只要通行证在就跳过 verify。
     */
    private static final Duration VERIFIED_TTL = Duration.ofMinutes(10);

    private static String normalize(String target) {
        if (!StringUtils.hasText(target)) {
            throw new BizException("邮箱不能为空");
        }
        return target.trim().toLowerCase(Locale.ROOT);
    }

    /** 发送验证码;返回验证码(仅 dev 且未配邮件时由控制层回显) */
    public String send(String email, String clientIp) {
        // ① 先按 IP 限流:被限流的请求不消耗邮箱维度的冷却
        checkIp(clientIp);

        String target = normalize(email);

        Boolean first = redis.opsForValue()
                .setIfAbsent(cooldownKey(target), "1", Duration.ofSeconds(cooldownSeconds));
        if (!Boolean.TRUE.equals(first)) {
            Long ttl = redis.getExpire(cooldownKey(target), TimeUnit.SECONDS);
            long wait = (ttl == null || ttl <= 0) ? cooldownSeconds : ttl;
            throw new BizException("发送太频繁,请 " + wait + " 秒后再试");
        }

        try {
            String code = String.format("%06d", RANDOM.nextInt(1_000_000));
            redis.opsForValue().set(codeKey(target), code, Duration.ofSeconds(ttlSeconds));
            redis.delete(attemptsKey(target));

            if (mailService.enabled()) {
                mailService.sendCode(target, code).whenComplete((ok, ex) -> {
                    // 这个回调跑在 mail-* 线程里,不阻塞用户请求
                    if (!Boolean.TRUE.equals(ok)) {
                        // 发信失败:回滚限频和验证码,让用户能【立刻重发】
                        redis.delete(cooldownKey(target));
                        redis.delete(codeKey(target));
                        log.warn("[验证码] 邮件发送失败,已回滚限频 target={}", mask(target));
                    }
                });
            } else {
                log.info("[验证码] target={} code={} 有效期={}秒(未配置 SMTP,开发模式)",
                        target, code, ttlSeconds);
            }

            return code;
        } catch (RuntimeException e) {
            redis.delete(cooldownKey(target));
            redis.delete(codeKey(target));
            throw e;
        }
    }

    /**
     * 按 IP 限流(固定窗口 1 分钟)。
     * <p>和 LoginAttemptService#checkIp 同一套写法:INCR 首次设置过期,超阈值直接拒绝。
     * IP 为空(极端情况取不到)时跳过,不能让请求因为拿不到 IP 就发不了码。
     */
    private void checkIp(String clientIp) {
        if (!StringUtils.hasText(clientIp)) {
            return;
        }
        String key = "email-code:ip:" + clientIp;
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1L) {
            redis.expire(key, Duration.ofMinutes(1));
        }
        if (n != null && n > ipMaxPerMinute) {
            log.warn("[验证码] IP 限流触发 ip={} 次数={}", clientIp, n);
            throw new BizException("操作过于频繁,请稍后再试");
        }
    }

    /** 校验并消费,原子 */
    public void verify(String email, String input) {
        String target = normalize(email);

        Long r = redis.execute(VERIFY_SCRIPT,
                List.of(codeKey(target), attemptsKey(target)),
                input == null ? "" : input,
                String.valueOf(ttlSeconds),
                String.valueOf(maxAttempts));

        long result = (r == null) ? -1L : r;
        if (result == -1L) {
            throw new BizException("请先获取验证码");
        }
        if (result == -2L) {
            throw new BizException("错误次数过多,请重新获取验证码");
        }
        if (result != 1L) {
            throw new BizException("验证码错误");
        }
    }

    public boolean mailEnabled() {
        return StringUtils.hasText(smtpUser);
    }



    /* ==================== 验证通行证 ==================== */

    /** 验证码校验通过后发放;10 分钟内同一邮箱再提交注册,不必重新收码 */
    public void grantVerified(String email) {
        redis.opsForValue().set(verifiedKey(normalize(email)), "1", VERIFIED_TTL);
    }

    /** 该邮箱是否持有未过期的通行证 */
    public boolean isVerified(String email) {
        return Boolean.TRUE.equals(redis.hasKey(verifiedKey(normalize(email))));
    }

    /** 注册成功/主动作废时清掉,保证通行证只服务这一轮注册流程 */
    public void clearVerified(String email) {
        redis.delete(verifiedKey(normalize(email)));
    }

    /** 日志脱敏:阈值与展示层统一走 MaskUtil */
    private static String mask(String email) {
        return MaskUtil.maskEmail(email);
    }
}
