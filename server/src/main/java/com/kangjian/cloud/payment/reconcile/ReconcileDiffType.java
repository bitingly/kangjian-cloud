package com.kangjian.cloud.payment.reconcile;

/**
 * 对账差异类型。
 *
 * <p>每一项都对应一种"钱和账对不上"的具体形态。分成两类:
 * <ul>
 *   <li>本地差异可在交易时登记，也可通过定时自检查出。</li>
 *   <li>渠道比对需要渠道提供账单。</li>
 * </ul>
 *
 * <p>为什么值得分这么细:同样是"对不上",处理方式完全不同 ——
 * 掉单要补单,金额不符要报警冻结,状态滞后可能只是渠道延迟,查一次就够。
 * 笼统记一条"有差异"等于把判断责任全推给值班的人。
 */
public enum ReconcileDiffType {

    /** 订单标了已支付,但库里找不到任何一条成功的支付单 —— 最危险的一种:凭空多出一笔已付订单 */
    ORDER_PAID_WITHOUT_PAYMENT("订单已支付,但没有成功的支付单"),

    /** 支付单已成功,订单却不是已支付 —— 典型的"钱收了单没变",入账事务中途失败或被回滚 */
    PAYMENT_SUCCESS_ORDER_UNPAID("支付单已成功,订单未标记已支付"),

    PAYMENT_SUCCESS_NOT_APPLIED("渠道已收款,该笔支付未应用到订单"),

    /** 支付单成功但没有渠道交易号 —— 事后无法和渠道对账,也证明入账走的不是正常回调路径 */
    MISSING_TRADE_NO("支付单已成功,但缺少渠道交易号"),

    /** 支付单金额与订单应付金额不一致 —— 数据被改过或串了单 */
    AMOUNT_MISMATCH("支付单金额与订单应付金额不一致"),

    /** 退款单已退款,订单支付状态却不是已退款 —— 钱退了但订单还显示已付 */
    REFUND_DONE_ORDER_NOT_REFUNDED("退款已完成,订单支付状态未同步"),

    /** 渠道账单里有这笔付款,本地却查不到成功的支付单 —— 掉单,用户付了钱系统不知道 */
    CHANNEL_PAID_LOCAL_MISSING("渠道已收款,本地无成功支付单"),

    /** 渠道收的金额和本地记的金额对不上 —— 必须立刻人工介入 */
    CHANNEL_AMOUNT_MISMATCH("渠道金额与本地金额不一致"),

    /** 本地记了成功,渠道账单里没有这笔 —— 可能是假支付,也可能是渠道账单延迟 */
    LOCAL_PAID_CHANNEL_MISSING("本地已入账,渠道账单无此笔");

    private final String label;

    ReconcileDiffType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** 是否属于渠道侧比对(需要渠道账单才能查) */
    public boolean requiresChannelBill() {
        return this == CHANNEL_PAID_LOCAL_MISSING
                || this == CHANNEL_AMOUNT_MISMATCH
                || this == LOCAL_PAID_CHANNEL_MISSING;
    }
}
