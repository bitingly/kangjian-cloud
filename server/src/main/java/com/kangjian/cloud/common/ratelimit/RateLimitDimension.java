package com.kangjian.cloud.common.ratelimit;

/**
 * 限流的计数维度。
 *
 * <p>选维度比选阈值更容易出错:
 * <ul>
 *   <li><b>USER</b> —— 下单、预约这类"一个人干一件事"的接口。按 userId 计,
 *       同一个人换 IP 也绕不过去;</li>
 *   <li><b>IP</b> —— 登录、验证码这类"还没有身份"的接口。此时没有 userId,
 *       只能按来源 IP 计(IP 的取值已经由 ClientIpUtil 处理过伪造风险);</li>
 *   <li><b>GLOBAL</b> —— 保护下游资源的接口(比如导出、批量任务),
 *       Redis 正常时全站共享一个配额,Redis 不可用时每实例各自限流。</li>
 * </ul>
 */
public enum RateLimitDimension {

    /** 按登录用户;取不到用户时自动降级为 IP,不会变成"所有人共享一个桶" */
    USER,

    /** 按客户端 IP */
    IP,

    /** Redis 正常时全站共享配额,降级时按实例计数 */
    GLOBAL
}
