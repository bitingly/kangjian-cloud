package com.kangjian.cloud.auth.service;

import com.kangjian.cloud.common.exception.BizException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 验证码服务(Redis 版,生产化)。
 *   sms:code:{target}      验证码       TTL = kj.sms.ttl-seconds
 *   sms:attempts:{target}  错误次数     TTL 同验证码
 *   sms:cooldown:{target}  发送限频     TTL = kj.sms.cooldown-seconds
 *
 * 校验用 Lua 保证"取码-计数-比对-消费"原子,杜绝并发重放。
 * 邮件发给【用户自己填写的邮箱】。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SmsCodeService {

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
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final Environment environment;

    @Value("${kj.sms.ttl-seconds:300}")
    private long ttlSeconds;

    @Value("${kj.sms.cooldown-seconds:60}")
    private long cooldownSeconds;

    @Value("${kj.sms.max-attempts:5}")
    private int maxAttempts;

    @Value("${spring.mail.username:}")
    private String smtpUser;

    @PostConstruct
    public void checkMailConfig() {
        if (environment.acceptsProfiles(Profiles.of("prod")) && !mailEnabled()) {
            throw new IllegalStateException("生产环境必须配置 SMTP_USER / SMTP_PASS");
        }
    }

    private static String codeKey(String t)     { return "sms:code:" + t; }//验证码
    private static String attemptsKey(String t) { return "sms:attempts:" + t; }//错误次数
    private static String cooldownKey(String t) { return "sms:cooldown:" + t; }//发送限频

    private static String normalize(String target) {
        if (!StringUtils.hasText(target)) {
            throw new BizException("邮箱不能为空");
        }
        return target.trim().toLowerCase(Locale.ROOT);
    }

    /** 发送验证码;返回验证码(仅 dev 且未配邮件时由控制层回显) */
    public String send(String email) {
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

            boolean mailed = trySendMail(target, code);
            if (mailEnabled() && !mailed) {
                throw new BizException("验证码发送失败,请稍后重试");
            }
            if (mailEnabled()) {
                log.info("[验证码] 已发送至 {} ,有效期 {} 秒", mask(target), ttlSeconds);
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

    private boolean trySendMail(String target, String code) {
        if (!mailEnabled()) {
            return false;
        }
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null) {
            return false;
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(smtpUser);
            msg.setTo(target);
            msg.setSubject("【康检云】注册验证码");
            msg.setText("您的验证码是:" + code + ",5 分钟内有效。\n如非本人操作请忽略本邮件。");
            sender.send(msg);
            return true;
        } catch (MailException e) {
            log.error("[验证码] 邮件发送失败 target={}", mask(target), e);
            return false;
        }
    }

    private static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 2) {
            return "***" + email.substring(Math.max(0, at));
        }
        return email.substring(0, 2) + "***" + email.substring(at);
    }
}