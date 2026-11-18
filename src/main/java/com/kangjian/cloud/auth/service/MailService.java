package com.kangjian.cloud.auth.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;

/**
 * 邮件发送服务(异步)。
 * ★ 发送成功/失败都会在 Redis 里累加当日计数,便于监控。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final StringRedisTemplate redis;

    @Value("${spring.mail.username:}")
    private String smtpUser;

    public boolean enabled() {
        return StringUtils.hasText(smtpUser);
    }

    /** 异步发送验证码邮件;返回 true=成功 false=失败(供调用方做失败回滚) */
    @Async("mailExecutor")
    public CompletableFuture<Boolean> sendCode(String target, String code) {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null) {
            log.warn("[邮件] JavaMailSender 未就绪,跳过发送 target={}", mask(target));
            stat("fail");
            return CompletableFuture.completedFuture(false);
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(smtpUser);
            msg.setTo(target);
            msg.setSubject("【康检云】注册验证码");
            msg.setText("您的验证码是:" + code + ",5 分钟内有效。\n如非本人操作请忽略本邮件。");
            sender.send(msg);

            log.info("[邮件] 发送成功 target={} thread={}",
                    mask(target), Thread.currentThread().getName());
            stat("ok");
            return CompletableFuture.completedFuture(true);
        } catch (MailException e) {
            log.error("[邮件] 发送失败 target={} thread={}",
                    mask(target), Thread.currentThread().getName(), e);
            stat("fail");
            return CompletableFuture.completedFuture(false);
        }
    }

    /** 当日成功/失败计数(监控用):mail:stat:ok:2026-11-18 */
    private void stat(String type) {
        try {
            String key = "mail:stat:" + type + ":" + LocalDate.now();
            Long n = redis.opsForValue().increment(key);
            if (n != null && n == 1L) {
                redis.expire(key, Duration.ofDays(7));
            }
        } catch (Exception ignore) {
            // 统计失败不影响主流程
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