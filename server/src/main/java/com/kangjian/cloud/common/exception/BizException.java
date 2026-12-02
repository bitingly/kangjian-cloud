package com.kangjian.cloud.common.exception;

import com.kangjian.cloud.common.result.RCode;
import lombok.Getter;

/**
 * 业务异常:哪里都能 throw,由 GlobalExceptionHandler 统一转成 R。
 *
 * ★ P1-15:以前两个带 int code 的构造器都把入参 code 丢掉、写死 400,
 *   而且 (int code) 那个连 super(msg) 都没有 → getMessage() 返回 null → 前端弹"请求失败":
 *
 *     throw new BizException(409, "库存不足")  →  {"code":400,"msg":"库存不足"}   (code 被丢了)
 *     throw new BizException(409)              →  {"code":400,"msg":null}        (code、msg 都丢了)
 *
 *   现在 code 原样保留,msg 为空时给一句兜底文案,保证响应里永远有可读的 msg。
 *
 * ★ 兼容性:全项目的 throw 走的都是 new BizException(String) → code 仍然是 400,
 *   没有一处已有接口的返回码会变(不会把 400 变成 500)。
 */
@Getter
public class BizException extends RuntimeException {

    /** msg 缺失时的兜底文案,避免前端拿到 {"msg":null} */
    public static final String DEFAULT_MSG = "请求处理失败,请稍后重试";

    private final int code;

    public BizException(String msg) {
        super(msg);
        this.code = RCode.BAD_REQUEST.getCode();
    }

    /** 只给状态码:code 保留,文案走兜底 */
    public BizException(int code) {
        super(DEFAULT_MSG);
        this.code = code;
    }

    /** 状态码 + 文案:★ 保留入参 code(以前这里写死成了 400) */
    public BizException(int code, String msg) {
        super(hasText(msg) ? msg : DEFAULT_MSG);
        this.code = code;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
