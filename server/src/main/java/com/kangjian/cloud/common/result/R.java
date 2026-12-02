package com.kangjian.cloud.common.result;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.Getter;

/**
 * 统一返回体。★ 字段名必须是 code / msg / data —— 前端就是这么拆壳的。
 */
@Data
@Schema(description = "统一返回体")
public class R<T> {

    @Schema(description = "状态码")
    private int code;
    @Schema(description = "状态描述")
    @Getter
    private String msg;
    @Schema(description = "数据")
    private T data;

    private R(int code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
    }

    @Schema(description = "成功")
    /** 成功 + 数据 */
    public static <T> R<T> ok(T data) {
        return new R<>(RCode.OK.getCode(), RCode.OK.getMsg(), data);
    }

    @Schema(description = "成功")
    /** 成功 + 无数据 */
    public static <T> R<T> ok() {
        return ok(null);
    }

    @Schema(description = "失败")
    /** 失败(用枚举) */
    public static <T> R<T> fail(RCode rc) {
        return new R<>(rc.getCode(), rc.getMsg(), null);
    }

    @Schema(description = "失败")
    /** 失败(自定义) */
    public static <T> R<T> fail(int code, String msg) {
        return new R<>(code, msg, null);
    }
}