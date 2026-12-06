package com.kangjian.cloud.common.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 取客户端真实 IP。
 *
 * <p><b>为什么不能直接取 X-Forwarded-For 的第一段:</b>
 * nginx 用 {@code $proxy_add_x_forwarded_for} 写这个头,语义是「在原值后面追加真实 IP」。
 * 客户端自己带一段伪造的 {@code X-Forwarded-For: 1.2.3.4} 时,头会变成
 * {@code 1.2.3.4, 真实IP} —— 取第一段等于让攻击者自己填 IP,登录限流、验证码限流全部可绕过。
 *
 * <p><b>规则:</b>只有请求来自可信代理(本机 / 内网 nginx / docker 网桥)时才看转发头,
 * 否则一律用 {@code remoteAddr}(客户端直连时,任何转发头都不可信)。
 * 转发头优先 {@code X-Real-IP}(nginx 用 {@code $remote_addr} 覆盖写,客户端伪造的同名头会被丢弃),
 * 其次取 {@code X-Forwarded-For} 的<b>最后一段</b>(可信代理追加的那条)。
 */
public final class ClientIpUtil {

    private ClientIpUtil() {
    }

    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String remoteAddr = trim(request.getRemoteAddr());
        if (!isTrustedProxy(remoteAddr)) {
            return remoteAddr;
        }

        String realIp = trim(request.getHeader("X-Real-IP"));
        if (!realIp.isEmpty()) {
            return realIp;
        }

        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] parts = xff.split(",");
            String last = trim(parts[parts.length - 1]);
            if (!last.isEmpty()) {
                return last;
            }
        }
        return remoteAddr;
    }

    /** 可信代理 = 本机回环或私网段(内网 nginx / docker 网桥);公网直连的 remoteAddr 不信任何转发头 */
    private static boolean isTrustedProxy(String ip) {
        if (ip.isEmpty()) {
            return false;
        }
        if ("::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return true;
        }
        if (ip.startsWith("127.") || ip.startsWith("10.") || ip.startsWith("192.168.")) {
            return true;
        }
        // 172.16.0.0 ~ 172.31.255.255(docker 默认网段、常见内网)
        if (ip.startsWith("172.")) {
            int dot = ip.indexOf('.', 4);
            if (dot > 4) {
                try {
                    int second = Integer.parseInt(ip.substring(4, dot));
                    return second >= 16 && second <= 31;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return false;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
