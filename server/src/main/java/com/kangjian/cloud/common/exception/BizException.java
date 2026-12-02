package com.kangjian.cloud.common.exception;

import com.kangjian.cloud.common.result.RCode;
import lombok.Getter;

/**
 * 业务异常:任意层可抛出,由 GlobalExceptionHandler 统一转成 R。
 * <p>
 * 两个带 int code 的构造器保留入参 code,msg 为空时给兜底文案,保证响应里始终有可读 msg。
 * 现有调用都走 new BizException(String),code 仍为 400,已有接口的返回码不受影响。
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

    /** 状态码 + 文案:保留入参 code(以前这里写死成了 400) */
    public BizException(int code, String msg) {
        super(hasText(msg) ? msg : DEFAULT_MSG);
        this.code = code;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
