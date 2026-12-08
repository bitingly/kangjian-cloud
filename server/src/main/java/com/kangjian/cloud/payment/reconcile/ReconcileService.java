package com.kangjian.cloud.payment.reconcile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.config.PayProperties;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.RefundEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.mapper.RefundMapper;
import com.kangjian.cloud.payment.channel.ChannelBill;
import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.entity.PaymentEntity;
import com.kangjian.cloud.payment.mapper.PaymentMapper;
import com.kangjian.cloud.payment.reconcile.entity.ReconcileDiffEntity;
import com.kangjian.cloud.payment.reconcile.mapper.ReconcileDiffMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * T+1 对账。
 *
 * <p><b>对账在企业里是什么地位:</b>只要涉及第三方支付,就一定有"两边账对不上"的一天 ——
 * 回调丢了、渠道延迟、重复通知、退款状态不同步。对账不是可选功能,是发现这些问题的唯一手段。
 * 没有对账的支付系统,出了问题要靠用户投诉才知道。
 *
 * <p><b>为什么分两层:</b>
 * <ul>
 *   <li>本地自检 —— 只查自己的订单表/支付表/退款表之间是否自洽。不依赖任何外部条件,
 *       mock 渠道、没配支付宝密钥都能跑,上线第一天就有价值。</li>
 *   <li>渠道比对 —— 拉渠道日账单逐笔对。只有渠道实现了 {@link PaymentChannel#queryBill} 才跑;
 *       返回空列表就跳过,不影响本地自检。</li>
 * </ul>
 *
 * <p><b>为什么只记差异不自动修:</b>自动把"本地没入账"补成已支付,等于把"回调丢了"这种
 * 真实故障变成"每天凌晨被悄悄改对" —— 故障一直存在却没人知道,直到金额对不上。
 * 所以差异落 {@code oms_reconcile_diff} + 打 warn,由人判断是补单、是渠道延迟,还是真丢了钱。
 *
 * <p><b>为什么按业务日限定范围:</b>全表扫在订单量上来之后就是凌晨的定时炸弹。
 * T+1 只看昨天发生的交易,数据量可控;历史遗留问题靠一次手动全量体检。
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kj.reconcile", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ReconcileService {

    /** 单批上限:防止某天数据异常多时把内存打满。超出会在日志里提示,不会静默截断。 */
    private static final int BATCH_LIMIT = 5000;

    private final OrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;
    private final ReconcileDiffMapper diffMapper;
    private final Map<String, PaymentChannel> channels;
    private final PayProperties payProperties;

    /** 对账哪一天:1 = 昨天(T+1)。调大可以回溯补跑。 */
    @Value("${kj.reconcile.lookback-days:1}")
    private int lookbackDays;

    /**
     * 每天凌晨 3 点跑,避开业务高峰。
     * cron 用 Spring 的 6 位格式(秒 分 时 日 月 周),可用 kj.reconcile.cron 覆盖。
     */
    @Scheduled(cron = "${kj.reconcile.cron:0 0 3 * * ?}")
    public void reconcileDaily() {
        LocalDate billDate = LocalDate.now().minusDays(Math.max(1, lookbackDays));
        try {
            run(billDate);
        } catch (Exception e) {
            // 对账失败绝不能影响其它定时任务,更不能把应用搞挂 —— 只记日志,等下一次
            log.error("[对账] 对账任务执行失败 billDate={}", billDate, e);
        }
    }

    /**
     * 对指定业务日跑一次对账(手动触发也走这里)。
     *
     * @param billDate 业务日
     * @return 本次查出的差异数与是否做了渠道比对
     */
    public ReconcileSummary run(LocalDate billDate) {
        long begin = System.currentTimeMillis();
        // 左闭右开:[当天 00:00, 次日 00:00),避免边界那一刻被算进两天
        LocalDateTime start = billDate.atStartOfDay();
        LocalDateTime end = billDate.plusDays(1).atStartOfDay();

        log.info("[对账] 开始对账 billDate={} 区间=[{}, {})", billDate, start, end);

        int local = checkLocalConsistency(billDate, start, end);
        ChannelCheckResult channelResult = checkChannelBill(billDate, start, end);

        log.info("[对账] 对账完成 billDate={} 本地差异={} 渠道差异={} 渠道账单={} 耗时={}ms",
                billDate, local, channelResult.diffs, channelResult.checked ? "已比对" : "未提供,跳过",
                System.currentTimeMillis() - begin);

        return new ReconcileSummary(billDate, local, channelResult.diffs, channelResult.checked);
    }

    /**
     * 查某个业务日的差异列表(运维查看 / 手动补跑后核对用)。
     *
     * @param billDate 业务日,传 null 查全部
     * @param status   差异状态,传 null 查全部;0 = 只看待处理的
     */
    public List<ReconcileDiffEntity> listDiffs(LocalDate billDate, Integer status) {
        return diffMapper.selectList(new LambdaQueryWrapper<ReconcileDiffEntity>()
                .eq(billDate != null, ReconcileDiffEntity::getBillDate, billDate)
                .eq(status != null, ReconcileDiffEntity::getStatus, status)
                .orderByAsc(ReconcileDiffEntity::getId));
    }

    // ==================== 本地自检 ====================

    /**
     * 本地三张表之间的自洽性检查。
     *
     * <p>覆盖四种矛盾,每种都对应一种真实故障:
     * <ol>
     *   <li>支付单成功但订单没标已支付 —— 入账事务中途失败(钱收了单没变)</li>
     *   <li>订单标了已支付但没有任何成功支付单 —— 最危险,凭空多出一笔已付订单</li>
     *   <li>支付单成功但没有渠道交易号 —— 走的不是正常回调路径,事后无法对账</li>
     *   <li>金额不一致 —— 数据被改过或串了单</li>
     *   <li>退款已完成但订单还显示已支付 —— 钱退了订单没同步</li>
     * </ol>
     */
    private int checkLocalConsistency(LocalDate billDate, LocalDateTime start, LocalDateTime end) {
        int before = countDiffs(billDate);

        // ① 支付单视角:成功的支付单,订单必须也是已支付、金额必须一致、必须有渠道流水号
        List<PaymentEntity> paidPayments = paymentMapper.selectList(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getStatus, 1)
                .ge(PaymentEntity::getCreateTime, start)
                .lt(PaymentEntity::getCreateTime, end)
                .last("limit " + BATCH_LIMIT));
        if (paidPayments.size() >= BATCH_LIMIT) {
            log.warn("[对账] 成功支付单达到单批上限 {},可能漏对一部分,请调大 BATCH_LIMIT 或缩小范围", BATCH_LIMIT);
        }

        for (PaymentEntity p : paidPayments) {
            OrderEntity order = orderMapper.selectById(p.getOrderId());

            if (order == null) {
                record(billDate, ReconcileDiffType.PAYMENT_SUCCESS_ORDER_UNPAID, null, p.getPayNo(),
                        p.getTradeNo(), p.getAmount(), null, "支付单关联的订单不存在");
                continue;
            }
            // 只有订单还停在 0(待支付)才是掉单。
            // payStatus=2(已退款)不算异常:先付款后退款,支付单 status 保持 1(成功)不变,
            // 订单 payStatus 落到 2 —— 这条链路是正常的,报出来就是误报。
            // (最初写成"payStatus 必须为 1",拿 12-01 的真实退款数据一跑就报了 9 条假差异。)
            if (Integer.valueOf(0).equals(order.getPayStatus()) && !Boolean.TRUE.equals(p.getReconcileRequired())) {
                record(billDate, ReconcileDiffType.PAYMENT_SUCCESS_ORDER_UNPAID, order.getOrderNo(),
                        p.getPayNo(), p.getTradeNo(), p.getAmount(), null,
                        "支付单已成功,订单仍为待支付(payStatus=0)");
            }
            if (!StringUtils.hasText(p.getTradeNo())) {
                record(billDate, ReconcileDiffType.MISSING_TRADE_NO, order.getOrderNo(), p.getPayNo(),
                        null, p.getAmount(), null, "支付单已成功但 trade_no 为空,无法与渠道对账");
            }
            if (!sameAmount(p.getAmount(), order.getPayAmount())) {
                record(billDate, ReconcileDiffType.AMOUNT_MISMATCH, order.getOrderNo(), p.getPayNo(),
                        p.getTradeNo(), p.getAmount(), null,
                        "支付单金额=" + p.getAmount() + " 订单应付=" + order.getPayAmount());
            }
        }

        // ② 订单视角:标了已支付的订单,必须能找到至少一条成功的支付单
        List<OrderEntity> paidOrders = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getPayStatus, 1)
                .ge(OrderEntity::getPayTime, start)
                .lt(OrderEntity::getPayTime, end)
                .last("limit " + BATCH_LIMIT));
        if (paidOrders.size() >= BATCH_LIMIT) {
            log.warn("[对账] 已支付订单达到单批上限 {},可能漏对一部分", BATCH_LIMIT);
        }

        for (OrderEntity o : paidOrders) {
            Long cnt = paymentMapper.selectCount(new LambdaQueryWrapper<PaymentEntity>()
                    .eq(PaymentEntity::getOrderId, o.getId())
                    .eq(PaymentEntity::getReconcileRequired, false)
                    .eq(PaymentEntity::getStatus, 1));
            if (cnt == null || cnt == 0) {
                record(billDate, ReconcileDiffType.ORDER_PAID_WITHOUT_PAYMENT, o.getOrderNo(), null,
                        o.getTradeNo(), o.getPayAmount(), null, "订单 payStatus=1 但没有任何成功的支付单");
            }
        }

        // ③ 退款视角:已退款的退款单,订单支付状态必须落到 2 已退款
        List<RefundEntity> refunded = refundMapper.selectList(new LambdaQueryWrapper<RefundEntity>()
                .eq(RefundEntity::getStatus, 3)
                .ge(RefundEntity::getRefundTime, start)
                .lt(RefundEntity::getRefundTime, end)
                .last("limit " + BATCH_LIMIT));

        for (RefundEntity r : refunded) {
            OrderEntity order = orderMapper.selectById(r.getOrderId());
            if (order != null && !Integer.valueOf(2).equals(order.getPayStatus())) {
                record(billDate, ReconcileDiffType.REFUND_DONE_ORDER_NOT_REFUNDED, order.getOrderNo(),
                        null, r.getTradeNo(), r.getAmount(), null,
                        "退款单已退款,订单 payStatus=" + order.getPayStatus() + ",应为 2");
            }
        }

        return countDiffs(billDate) - before;
    }

    // ==================== 渠道比对 ====================

    /**
     * 拉渠道账单和本地支付单逐笔比对。
     *
     * <p>渠道没实现 {@link PaymentChannel#queryBill}(返回空列表)就直接跳过 ——
     * mock 渠道没有真实流水,支付宝日账单要额外签约和解析,不配也能先跑本地自检。
     */
    private ChannelCheckResult checkChannelBill(LocalDate billDate, LocalDateTime start, LocalDateTime end) {
        PaymentChannel channel = channels.get(resolveChannelCode());
        if (channel == null) {
            log.warn("[对账] 支付渠道未配置,跳过渠道比对 channel={}", payProperties.getChannel());
            return new ChannelCheckResult(0, false);
        }

        List<ChannelBill> bills;
        try {
            bills = channel.queryBill(billDate);
        } catch (Exception e) {
            // 拉账单失败不能连累本地自检的结果,更不能把任务搞挂
            log.error("[对账] 拉取渠道账单失败,跳过渠道比对 billDate={}", billDate, e);
            return new ChannelCheckResult(0, false);
        }

        if (bills == null || bills.isEmpty()) {
            log.info("[对账] 渠道 {} 未提供 {} 的账单,仅执行本地自检", channel.code(), billDate);
            return new ChannelCheckResult(0, false);
        }

        int before = countDiffs(billDate);

        // 本地这一天的成功支付单,按 payNo 建索引供逐笔比对
        List<PaymentEntity> localPaid = paymentMapper.selectList(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getStatus, 1)
                .ge(PaymentEntity::getCreateTime, start)
                .lt(PaymentEntity::getCreateTime, end)
                .last("limit " + BATCH_LIMIT));

        for (ChannelBill bill : bills) {
            if (!bill.paid()) {
                continue;   // 渠道认为没付的钱不用比对,那是"没成交"
            }
            PaymentEntity local = findByPayNo(localPaid, bill.payNo());
            if (local == null) {
                // 渠道收了钱,本地没有成功支付单 —— 掉单,最需要人工处理的一类
                record(billDate, ReconcileDiffType.CHANNEL_PAID_LOCAL_MISSING, null, bill.payNo(),
                        bill.tradeNo(), null, bill.amount(), "渠道已收款,本地查不到成功的支付单");
                continue;
            }
            if (!sameAmount(bill.amount(), local.getAmount())) {
                record(billDate, ReconcileDiffType.CHANNEL_AMOUNT_MISMATCH, local.getOrderNo(),
                        local.getPayNo(), bill.tradeNo(), local.getAmount(), bill.amount(),
                        "渠道金额=" + bill.amount() + " 本地金额=" + local.getAmount());
            }
        }

        // 反向:本地记了成功,渠道账单里却没有
        for (PaymentEntity local : localPaid) {
            boolean inBill = bills.stream().anyMatch(b -> b.paid() && local.getPayNo().equals(b.payNo()));
            if (!inBill) {
                record(billDate, ReconcileDiffType.LOCAL_PAID_CHANNEL_MISSING, local.getOrderNo(),
                        local.getPayNo(), local.getTradeNo(), local.getAmount(), null,
                        "本地支付单已成功,渠道账单中无此笔(可能是渠道账单延迟,也可能是不存在的支付)");
            }
        }

        return new ChannelCheckResult(countDiffs(billDate) - before, true);
    }

    // ==================== 公共部分 ====================

    /**
     * 记一条差异。
     *
     * <p>同一个业务日、同一类型、同一单号只记一次:对账任务可能被手动重跑,
     * 不去重的话每次重跑都把同一批差异再插一遍,表很快就没法看了。
     * 不做唯一索引是因为"上次报了这次还报"本身是有用信息(说明还没人处理)。
     */
    private void record(LocalDate billDate, ReconcileDiffType type, String orderNo, String payNo,
                        String tradeNo, BigDecimal localAmount, BigDecimal channelAmount, String detail) {
        Long exists = diffMapper.selectCount(new LambdaQueryWrapper<ReconcileDiffEntity>()
                .eq(ReconcileDiffEntity::getBillDate, billDate)
                .eq(ReconcileDiffEntity::getDiffType, type.name())
                .eq(StringUtils.hasText(orderNo), ReconcileDiffEntity::getOrderNo, orderNo)
                .eq(StringUtils.hasText(payNo), ReconcileDiffEntity::getPayNo, payNo)
                .eq(StringUtils.hasText(tradeNo), ReconcileDiffEntity::getTradeNo, tradeNo));
        if (exists != null && exists > 0) {
            log.debug("[对账] 差异已存在,跳过 billDate={} type={} payNo={} orderNo={}",
                    billDate, type, payNo, orderNo);
            return;
        }

        ReconcileDiffEntity diff = new ReconcileDiffEntity();
        diff.setBillDate(billDate);
        diff.setDiffType(type.name());
        diff.setOrderNo(orderNo);
        diff.setPayNo(payNo);
        diff.setTradeNo(tradeNo);
        diff.setLocalAmount(localAmount);
        diff.setChannelAmount(channelAmount);
        diff.setDetail(detail);
        diff.setStatus(ReconcileDiffEntity.STATUS_PENDING);
        diffMapper.insert(diff);

        // 用 warn 而不是 error:对账发现差异是"需要人看一眼",不是"系统坏了"。
        // 真要报警接监控平台,也是按 diff_type 分级,不是一有差异就半夜叫人。
        log.warn("[对账] 发现差异 type={} [{}] orderNo={} payNo={} tradeNo={} detail={}",
                type, type.getLabel(), orderNo, payNo, tradeNo, detail);
    }

    /** 某业务日已记录的差异条数(用于统计本次新增了多少) */
    private int countDiffs(LocalDate billDate) {        Long n = diffMapper.selectCount(new LambdaQueryWrapper<ReconcileDiffEntity>()
                .eq(ReconcileDiffEntity::getBillDate, billDate));
        return n == null ? 0 : n.intValue();
    }

    private PaymentEntity findByPayNo(List<PaymentEntity> list, String payNo) {
        if (!StringUtils.hasText(payNo)) {
            return null;
        }
        return list.stream().filter(p -> payNo.equals(p.getPayNo())).findFirst().orElse(null);
    }

    /** 金额比对:两边都为 null 视为一致;只有一边为 null 视为不一致 */
    private boolean sameAmount(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        // 必须用 compareTo 而不是 equals:BigDecimal.equals 会把 10.0 和 10.00 判成不等
        return a.compareTo(b) == 0;
    }

    /** 和 PaymentService.resolveChannel 同一套规则:bean 名是小写,配置值可能是任意大小写 */
    private String resolveChannelCode() {
        String code = payProperties.getChannel();
        return StringUtils.hasText(code) ? code.trim().toLowerCase(Locale.ROOT) : null;
    }

    /** 渠道比对的返回:差异数 + 是否真的做了比对 */
    private record ChannelCheckResult(int diffs, boolean checked) {
    }
}
