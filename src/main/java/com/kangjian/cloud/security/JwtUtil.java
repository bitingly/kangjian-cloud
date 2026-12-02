package com.kangjian.cloud.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具:签发 / 解析。
 * ★ 密钥从配置读,绝不能硬编码在代码里(要能换、不能进 Git)
 */
@Slf4j
@Component
public class JwtUtil {

    @Value("${kj.jwt.secret:}")
    private String secret;

    @Value("${kj.jwt.expire-hours:24}")
    private long expireHours;

    /**
     * 启动自检。
     * ★ 密钥【不进 Git】:由 application-local.yml 提供,或环境变量 JWT_SECRET 覆盖。
     *   没配就直接启动失败,给一句能照着做的话,而不是等到第一次登录 Token 生成时才炸。
     */
    @PostConstruct
    void checkSecret() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "缺少 JWT 签名密钥:请在 src/main/resources/application-local.yml 里配置 kj.jwt.secret,"
                            + "或设置环境变量 JWT_SECRET。模板见 application-local.yml.example");
        }
        int bytes = secret.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 32) {
            throw new IllegalStateException("JWT 密钥太短:" + bytes + " 字节,HS256 要求至少 32 字节");
        }
        log.info("[安全] JWT 密钥已加载({} 字节),过期时间 {} 小时", bytes, expireHours);
    }

    /** 由字符串密钥生成 HMAC 密钥(HS256 要求至少 32 字节) */
    private SecretKey key() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 签发 token。
     * @param userId   用户 ID(放 sub)
     * @param username 账号/手机号
     * @param role     customer / admin
     */
    public String create(Long userId, String username, String role) {
        Date now = new Date();
        Date expire = new Date(now.getTime() + expireHours * 3600_000L);

        return Jwts.builder()
                .subject(String.valueOf(userId))   // sub 里放用户 ID
                .claim("username", username)       // 自定义字段
                .claim("role", role)
                .issuedAt(now)                     // 签发时间
                .expiration(expire)                // 过期时间
                .signWith(key())                   // 签名(HS256 自动选)
                .compact();
    }

    /**
     * 解析 token。
     * @return 合法则返回 Claims;过期/被篡改/格式错 → 返回 null
     */
    public Claims parse(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(key())             // ★ 验签:签名不对直接抛异常
                    .build()
                    .parseSignedClaims(token)      // 解析
                    .getPayload();
        } catch (Exception e) {
            // 过期、篡改、格式错误都走这里 → 统一当"未登录"
            return null;
        }
    }

    /** 便捷方法:从 token 取 userId */
    public Long getUserId(Claims claims) {
        return Long.valueOf(claims.getSubject());
    }

    /** 便捷方法:从 token 取角色 */
    public String getRole(Claims claims) {
        return claims.get("role", String.class);
    }

}
