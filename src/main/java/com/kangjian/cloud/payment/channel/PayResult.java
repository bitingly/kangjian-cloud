package com.kangjian.cloud.payment.channel;

import lombok.Getter;

/**
 * 支付渠道的返回值(值对象)。
 *
 * 三种形态:
 *   FORM      支付宝电脑网站支付 → 一段自动提交的 <form> HTML
 *   REDIRECT  跳转支付页         → 一个 URL
 *   DONE      渠道已直接判定结果 → 成功 / 失败(如 MOCK)
 */
@Getter                                    // ★ 生成 getType()/getFormHtml()/getPayUrl()/getSuccess()
public class PayResult {

    /** 返回形态。public:别的包(Service)可能要用到 */
    public enum Type { FORM, REDIRECT, DONE }

    // ★ 四个字段:创建后不可修改 -> final
    private final Type type;

    /** type=FORM 时有值;其它形态为 null */
    private final String formHtml;

    /** type=REDIRECT 时有值;其它形态为 null */
    private final String payUrl;

    /**
     * type=DONE 时有值(true/false);其它形态为 null(表示"不适用")
     * ★ 用包装类型 Boolean:因为要能表达"没有值"
     *   基础类型 boolean 只能 true/false,null 会被转成 false -> 语义错
     */
    private final Boolean success;

    /** ★ private:外部不能 new,只能走下面的静态工厂方法,保证不会造出非法状态 */
    private PayResult(Type type, String formHtml, String payUrl, Boolean success) {
        this.type = type;
        this.formHtml = formHtml;
        this.payUrl = payUrl;
        this.success = success;
    }

    // ==================== 三种创建方式 ====================

    /** 支付宝:返回一段自动提交的 <form> HTML */
    public static PayResult form(String formHtml) {
        if (formHtml == null || formHtml.isBlank()) {
            throw new IllegalArgumentException("支付表单内容不能为空");
        }
        return new PayResult(Type.FORM, formHtml, null, null);
        //                                  ↑payUrl  ↑success 不适用 -> null
    }

    /** 跳转支付(收银台链接 / 二维码页) */
    public static PayResult redirect(String payUrl) {
        if (payUrl == null || payUrl.isBlank()) {
            throw new IllegalArgumentException("支付跳转地址不能为空");
        }
        return new PayResult(Type.REDIRECT, null, payUrl, null);
        //                                 ↑formHtml       ↑success
    }

    /** 渠道直接给出结果(MOCK,或主动查单已确认) */
    public static PayResult done(boolean success) {
        return new PayResult(Type.DONE, null, null, success);
    }

    // ==================== 便捷判断(调用方少写 if) ====================

    public boolean isForm() {
        return type == Type.FORM;
    }

    public boolean isRedirect() {
        return type == Type.REDIRECT;
    }

    public boolean isDone() {
        return type == Type.DONE;
    }
}