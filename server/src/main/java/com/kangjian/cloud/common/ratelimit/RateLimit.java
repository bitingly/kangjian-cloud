package com.kangjian.cloud.common.ratelimit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口级限流。
 *
 * <pre>
 *   // 下单:一个人一分钟最多 5 次
 *   &#64;RateLimit(key = "order:create", permits = 5, window = 60)
 *   public R&lt;OrderVO&gt; create(...)
 *
 *   // 无身份的接口按 IP 计
 *   &#64;RateLimit(key = "auth:sms", permits = 3, window = 60, dimension = RateLimitDimension.IP)
 * </pre>
 *
 * <p><b>与登录/验证码限流的区别:</b>后者是"业务规则"(失败 5 次锁号),写在 Service 里;
 * 这里是"入口保护",对所有请求生效、不区分成功失败,挡的是脚本刷接口。
 * 两者不互相替代。
 *
 * <p>阈值不要照抄:写之前先问"一个正常用户一分钟最可能点几次",
 * 再留 2~3 倍余量。卡太死会误伤正常用户,比不限流更糟。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimit {

    /** 业务名,参与拼 Redis key;留空则用「类名#方法名」 */
    String key() default "";

    /** 窗口内允许的请求次数 */
    int permits() default 10;

    /** 窗口长度(秒) */
    int window() default 60;

    /** 计数维度 */
    RateLimitDimension dimension() default RateLimitDimension.USER;

    /** 命中限流时的提示;留空则自动带出"还需等待 N 秒" */
    String message() default "";
}
