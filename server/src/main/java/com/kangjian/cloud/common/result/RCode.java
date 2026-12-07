package com.kangjian.cloud.common.result;


import lombok.Getter;

@Getter
public enum RCode {

    OK(200, "success"),
    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "登录已过期,请重新登录"),
    FORBIDDEN(403, "没有权限"),
    NOT_FOUND(404, "资源不存在"),
    /** 限流命中。HTTP 语义里 429 就是"请求过多,稍后再试",前端据此单独提示 */
    TOO_MANY_REQUESTS(429, "操作过于频繁,请稍后再试"),
    INTERNAL_ERROR(500, "服务器内部错误");

    private final int code;
    private final String msg;

    RCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }
}