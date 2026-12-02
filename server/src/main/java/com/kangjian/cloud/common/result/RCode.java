package com.kangjian.cloud.common.result;


import lombok.Getter;

@Getter
public enum RCode {

    OK(200, "success"),
    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "登录已过期,请重新登录"),
    FORBIDDEN(403, "没有权限"),
    NOT_FOUND(404, "资源不存在"),
    INTERNAL_ERROR(500, "服务器内部错误");

    private final int code;
    private final String msg;

    RCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }
}