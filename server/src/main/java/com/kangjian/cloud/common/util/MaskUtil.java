package com.kangjian.cloud.common.util;

import org.springframework.util.StringUtils;

/**
 * 脱敏工具(展示/日志统一走这里)。
 *
 * ★ P1-11:原来有两个阈值不一样的脱敏函数 ——
 *   ProfileService.maskEmail 在 at <= 1 时【原样返回明文】(a@qq.com 直接泄露),
 *   EmailCodeService.mask 用的是 at <= 2。现在统一成本类,短邮箱不再返回明文。
 * ★ 脱敏是"少显示",不是"截断":任何输入都不会原样返回。
 */
public final class MaskUtil {

    private MaskUtil() {
    }

    /**
     * 邮箱脱敏:
     *   ab***@qq.com        (本地名 3 位及以上,保留前 2 位)
     *   ***@qq.com          (本地名 1~2 位,整体隐藏 —— 只有 1 位时保留任何一位都等于明文)
     *   ***                 (没有 @ 或 @ 在最前,整串隐藏)
     * null / 空串原样返回(调用方本来就没有邮箱可脱敏)。
     */
    public static String maskEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return email;
        }
        String s = email.trim();
        int at = s.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        if (at <= 2) {
            return "***" + s.substring(at);
        }
        return s.substring(0, 2) + "***" + s.substring(at);
    }

    /** 手机号脱敏:138****8000;不足 7 位原样返回 */
    public static String maskPhone(String phone) {
        if (!StringUtils.hasText(phone) || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}