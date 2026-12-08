package com.kangjian.cloud.payment.reconcile;

import java.time.LocalDate;

/**
 * 一次对账的结果。
 *
 * @param billDate       对账业务日
 * @param localDiffs     本地自检查出的差异数
 * @param channelDiffs   渠道比对查出的差异数
 * @param channelChecked 渠道是否真的提供了账单(false = 只做了本地自检)
 */
public record ReconcileSummary(LocalDate billDate, int localDiffs, int channelDiffs, boolean channelChecked) {

    public int total() {
        return localDiffs + channelDiffs;
    }
}
