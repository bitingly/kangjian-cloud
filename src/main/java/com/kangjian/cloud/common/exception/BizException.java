package com.kangjian.cloud.common.exception;

import com.kangjian.cloud.common.result.RCode;
import lombok.Getter;

/** 业务异常:哪里都能 throw,由 GlobalExceptionHandler 统一转成 R */
@Getter
public class BizException extends RuntimeException {

    private final int code;

    public BizException(String msg) {
        super(msg);
        this.code = RCode.BAD_REQUEST.getCode();
    }

    public BizException(int code) {
        this.code = RCode.BAD_REQUEST.getCode();
    }
    public BizException(int code, String msg) {
        super(msg);
        this.code = RCode.BAD_REQUEST.getCode();
    }
}