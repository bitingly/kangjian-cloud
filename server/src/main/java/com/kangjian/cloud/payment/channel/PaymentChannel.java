package com.kangjian.cloud.payment.channel;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

public interface PaymentChannel {

    String code();

    PayResult prepay(PayContext context);

    boolean queryPaid(String payNo);

    /**
     * 退款。
     * 和支付一样是"渠道能力":mock 直接成功,支付宝调 alipay.trade.refund
     * refundNo 作为幂等键(out_request_no),重复请求不会重复退钱
     */
    RefundResult refund(RefundContext ctx);

    /**
     * 查询渠道侧实收金额。
     * <p>
     * 设计为 default 方法:属于可选能力,返回 null 表示渠道给不出金额,
     * 已有和未来的实现都无需改动。调用方只在非 null 时做"实收 vs 应付"比对。
     * <p>
     * 返回值:渠道确认已支付 → 实收金额(支付宝 alipay.trade.query 的 total_amount);
     * 未支付 / 查不到 / 渠道不支持 → null。
     *
     * @param payNo 支付单号(= 渠道的 out_trade_no)
     * @return 实收金额,拿不到为 null
     */
    default BigDecimal queryPaidAmount(String payNo) {
        return null;
    }

    /**
     * 拉取指定业务日的渠道账单(对账用)。
     * <p>
     * 设计为 default 方法:属于可选能力。默认返回空列表表示"该渠道不提供账单" ——
     * mock 渠道本来就没有真实流水,支付宝的日账单接口则需要额外的签约和下载解析,
     * 都不是必须有的。调用方据返回值判断:空列表 → 跳过渠道侧比对,只做本地一致性自检。
     * <p>
     * 这样对账任务在没有渠道账单的情况下依然有价值(本地各表之间的矛盾照样能查出来),
     * 而不是变成一个"配了才有用、配不了就完全跑不了"的摆设。
     *
     * @param billDate 业务日(通常是对账日的前一天)
     * @return 该日全部流水;渠道不支持时为空列表(不要返回 null)
     */
    default List<ChannelBill> queryBill(LocalDate billDate) {
        return Collections.emptyList();
    }

}
