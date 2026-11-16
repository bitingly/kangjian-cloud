package com.kangjian.cloud.security;

/**
 * 当前登录用户(ThreadLocal 存)。
 * ★ 必须在请求结束时 clear(),否则线程复用会导致用户数据串号。
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> ROLE = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(Long userId, String role) {
        USER_ID.set(userId);
        ROLE.set(role);
    }

    public static Long getUserId() {
        return USER_ID.get();
    }

    public static String getRole() {
        return ROLE.get();
    }

    /** 是不是 MIS 端管理员 */
    public static boolean isAdmin() {
        return "admin".equals(ROLE.get());
    }

    /** ★ 必须调用:清理,避免线程池复用导致串号 */
    public static void clear() {
        USER_ID.remove();
        ROLE.remove();
    }
}