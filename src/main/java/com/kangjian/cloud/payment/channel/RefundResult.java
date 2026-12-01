package com.kangjian.cloud.payment.channel;

import lombok.Getter;

/** 退款结果 */
@Getter
public class RefundResult {

    private final boolean success;

    /** 渠道退款流水号(对账用);mock 渠道是造出来的假号 */
    private final String tradeNo;

    private final String failReason;

    private RefundResult(boolean success, String tradeNo, String failReason) {
        this.success = success;
        this.tradeNo = tradeNo;
        this.failReason = failReason;
    }

    public static RefundResult ok(String tradeNo) {
        return new RefundResult(true, tradeNo, null);
    }

    public static RefundResult fail(String reason) {
        return new RefundResult(false, null, reason);
    }
}