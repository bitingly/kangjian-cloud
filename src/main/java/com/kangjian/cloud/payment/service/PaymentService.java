package com.kangjian.cloud.payment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.payment.channel.PayContext;
import com.kangjian.cloud.config.PayProperties;
import com.kangjian.cloud.payment.channel.PayResult;
import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.entity.PaymentEntity;
import com.kangjian.cloud.payment.mapper.PaymentMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.concurrent.ThreadLocalRandom;

import java.math.BigDecimal;

import java.time.format.DateTimeFormatter;

import java.time.LocalDateTime;

import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {

    /** 支付单号里的时间部分格式:yyyyMMddHHmmss */
    private static final DateTimeFormatter PAY_NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final Map<String, PaymentChannel> channels;
    private final PayProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public PayResult pay(String orderNo) {
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getCustomerId, UserContext.getUserId())
                .eq(OrderEntity::getOrderNo, orderNo)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }
        // ② 幂等:已支付直接返回"已完成"
        if (Integer.valueOf(1).equals(order.getPayStatus())) {
            return PayResult.done(true);        // ★ 渠道已经不需要了,直接给结果
        }

        // ③ 状态机
        if (!Integer.valueOf(0).equals(order.getStatus())) {
            throw new BizException("当前订单状态不能支付");
        }
        PayContext ctx = new PayContext();
        ctx.setPayNo(nextPayNo());                       // 新生成支付单号
        ctx.setAmount(order.getPayAmount());             // 从订单取
        ctx.setSubject(findSubject(order));
        ctx.setReturnUrl(properties.getAlipay().getReturnUrl());
        ctx.setNotifyUrl(properties.getAlipay().getNotifyUrl());

        // ④ 记录支付单
        // 先落库
        PaymentEntity payment = new PaymentEntity();
        payment.setPayNo(ctx.getPayNo());
        payment.setOrderId(order.getId());
        payment.setOrderNo(order.getOrderNo());
        payment.setChannel(properties.getChannel().toUpperCase());
        payment.setAmount(order.getPayAmount());
        payment.setStatus(0);                           // 0 待支付
        paymentMapper.insert(payment);// 订单明细第一个套餐名
        // ⑤ 调用支付渠道
        PaymentChannel channel = channels.get(properties.getChannel());   // ★ 按配置选,mock / alipay
        if (channel == null) {
            throw new BizException("支付渠道未配置");
        }
        PayResult result = channel.prepay(ctx);
        if (result.isDone()) {                                    // 渠道已直接给出结论(mock 就是这种)
            if (!Boolean.TRUE.equals(result.getSuccess())) {       // 判空安全,别用 == true
                throw new BizException("支付失败");
            }
            markPaid(ctx.getPayNo(), properties.getChannel().toUpperCase() + System.currentTimeMillis());
            return PayResult.done(true);
        }
        return result;

    }
    /**
     * 支付成功处理 —— 全项目【唯一】把订单改成"已支付"的地方。
     *
     *   它会被 3 个地方调用 —— ① Mock 渠道直接成功 ② return_url 主动查单成功 ③ 异步 notify
     *   写三遍 = 迟早有一处漏改 ✗ 状态就脏了 ✗
     *
     * 幂等:
     *   支付宝会重复通知同一个结果 ✓ 重复入账 = 重复记账 ✗ 所以进来先看支付单状态
     *
     */

    /**
     * 支付完成后确认结果(return_url 回调,不带回调里的金额)。
     * 等价于 confirmPaid(payNo, tradeNo, null) —— 回调没带金额就跳过"回调金额"那一层核对。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean confirmPaid(String payNo, String tradeNoFromParam) {
        return confirmPaid(payNo, tradeNoFromParam, null);
    }

    /**
     * 支付完成后确认结果(return_url / notify 都调它)。
     *
     * ★ 核心原则:【不信浏览器带回来的参数】✗
     *   return_url 上的 trade_status=TRADE_SUCCESS 是可以手打的 ✗
     *   所以这里必须【主动查单】,以支付宝服务端的答复为准 ✓
     *
     * @param declaredAmount 支付宝回调里给的 total_amount(notify 才有;return_url 传 null)。
     *                       ★ 它只做【交叉核对】:真正拿去和应付金额比的是主动查单查回来的
     *                       "渠道实收金额"。传 null = 回调没给金额,跳过这一层。
     * 返回 true = 已支付(会顺带入账)
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean confirmPaid(String payNo, String tradeNoFromParam, BigDecimal declaredAmount) {
        if (!StringUtils.hasText(payNo)) {
            log.warn("[支付] 回调缺少 out_trade_no");
            return false;
        }

        PaymentEntity payment = paymentMapper.selectOne(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getPayNo, payNo)
                .last("limit 1"));
        if (payment == null) {
            log.warn("[支付] 回调的支付单不存在 payNo={}", payNo);
            return false;
        }

        // 已经入账过 → 幂等返回
        if (Integer.valueOf(1).equals(payment.getStatus())) {
            return true;
        }

        // ★ 用【这笔支付单当初用的渠道】,不是当前全局配置 kj.pay.channel:
        //   配置从 alipay 改成 mock 之后,老订单回来回调会拿到 MockPaymentChannel
        //   → queryPaid() 永远 false → 订单永远确认不了支付
        PaymentChannel channel = resolveChannel(payment.getChannel());
        if (channel == null) {
            log.error("[支付] 支付渠道未配置 channel={} payNo={}", payment.getChannel(), payNo);
            return false;
        }

        // ★ 主动查单
        boolean paid = channel.queryPaid(payNo);
        if (!paid) {
            log.warn("[支付] 查单未支付 payNo={}", payNo);
            return false;
        }

        // ★ 渠道实收金额(P1-19):查单成功且已支付才拿得到;拿不到(null)= 跳过这一层比对
        BigDecimal paidAmount = channel.queryPaidAmount(payNo);

        // 回调声明的金额 vs 渠道查回来的实收金额:两边都有值就必须相等(防篡改 / 防串单)
        if (declaredAmount != null && paidAmount != null
                && declaredAmount.compareTo(paidAmount) != 0) {
            log.error("[支付] 回调金额与渠道实收金额不一致,拒绝入账 payNo={} 回调={} 实收={}",
                    payNo, declaredAmount, paidAmount);
            throw new BizException("支付金额与渠道实收金额不一致,已拒绝入账");
        }

        String tradeNo = StringUtils.hasText(tradeNoFromParam)
                ? tradeNoFromParam
                : "QUERY" + System.currentTimeMillis();
        // ★ 实收金额一路传到 markPaid,由它做"实收 vs 应付"的最后一道比对
        markPaid(payNo, tradeNo, paidAmount);
        return true;
    }
    /**
     * 按【支付单上记录的渠道】取渠道实现(P0-4)。
     * 支付单 channel 存的是大写(ALIPAY / MOCK),而 Spring 的 bean 名是小写(alipay / mock)。
     * 只有老数据 channel 为空时才退回当前配置,避免历史数据直接查不到渠道。
     */
    private PaymentChannel resolveChannel(String channelCode) {
        String code = StringUtils.hasText(channelCode)
                ? channelCode.trim()
                : properties.getChannel();
        if (!StringUtils.hasText(code)) {
            return null;
        }
        return channels.get(code.trim().toLowerCase(Locale.ROOT));
    }

    /** 不带渠道实收金额的入账(老调用方):等价于 markPaid(payNo, tradeNo, null) */
    private void markPaid(String payNo, String tradeNo) {
        markPaid(payNo, tradeNo, null);
    }

    /**
     * 支付成功处理(P1-19:入账前必须校验金额)。
     *
     * 老问题:这里只要走到就无条件把支付单置成功、订单置已支付,
     *         没有任何地方比对过"渠道实收金额"和"订单应付金额",
     *         于是一旦渠道侧金额可被改小(或者以后接了一个不校验金额的渠道),
     *         就会出现"付 1 分钱、订单标已支付"。
     *
     * @param paidAmount 渠道回传的【实收金额】。
     *                   现在由 PaymentChannel.queryPaidAmount() 提供:支付宝走 alipay.trade.query
     *                   拿 total_amount;mock / 拿不到金额的渠道返回 null。
     *                   传 null 时退化成两条一致性校验:
     *                     ① 支付单金额必须合法(非空、非负)
     *                     ② 支付单金额必须 == 订单应付金额(对不上就是数据被改过/串单)
     *                   传了非 null 就先做"渠道实收 vs 应付"比对,
     *                   "付 1 分钱标已支付"这条路就堵死了。
     */
    private void markPaid(String payNo, String tradeNo, BigDecimal paidAmount) {
        // ① 查支付单
        PaymentEntity payment = paymentMapper.selectOne(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getPayNo, payNo)
                .last("limit 1"));
        if (payment == null) {
            throw new BizException("支付单不存在");
        }

        // ② ★ 幂等:已经是成功状态就直接返回,不重复入账
        if (Integer.valueOf(1).equals(payment.getStatus())) {
            log.info("[支付] 重复入账请求,已忽略 payNo={}", payNo);
            return;
        }

        // ③ ★ 金额校验(P1-19):该收多少,记录里必须是多少
        BigDecimal expect = payment.getAmount();
        if (expect == null || expect.signum() < 0) {
            log.error("[支付] 支付单金额非法,拒绝入账 payNo={} amount={}", payNo, expect);
            throw new BizException("支付金额异常,已拒绝入账");
        }

        // ③.1 渠道实收 vs 应付(只有调用方真的拿到实收金额时才校验)
        if (paidAmount != null && paidAmount.compareTo(expect) != 0) {
            log.error("[支付] 渠道实收金额与应付不一致,拒绝入账 payNo={} 应付={} 实收={}",
                    payNo, expect, paidAmount);
            throw new BizException("支付金额与订单应付金额不一致,已拒绝入账");
        }

        // ③.2 支付单金额 vs 订单应付金额:两边对不上 = 数据被改过或串了单,一律不入账
        OrderEntity order = orderMapper.selectById(payment.getOrderId());
        if (order == null) {
            log.error("[支付] 支付单关联的订单不存在,拒绝入账 payNo={} orderId={}",
                    payNo, payment.getOrderId());
            throw new BizException("订单不存在,已拒绝入账");
        }
        if (order.getPayAmount() == null || order.getPayAmount().compareTo(expect) != 0) {
            log.error("[支付] 支付单金额与订单应付金额不一致,拒绝入账 payNo={} orderNo={} 订单应付={} 支付单={}",
                    payNo, payment.getOrderNo(), order.getPayAmount(), expect);
            throw new BizException("支付金额与订单应付金额不一致,已拒绝入账");
        }

        // ④ 更新支付单
        PaymentEntity paymentUpdate = new PaymentEntity();
        paymentUpdate.setId(payment.getId());
        paymentUpdate.setStatus(1);                        // 1 成功
        paymentUpdate.setTradeNo(tradeNo);
        paymentUpdate.setNotifyTime(LocalDateTime.now());
        paymentMapper.updateById(paymentUpdate);

        // ⑤ 更新订单(和上一步在同一个事务里)
        OrderEntity orderUpdate = new OrderEntity();
        orderUpdate.setId(payment.getOrderId());
        orderUpdate.setStatus(1);                          // 已支付待约号
        orderUpdate.setPayStatus(1);                       // 支付成功
        orderUpdate.setPayChannel(payment.getChannel());   // 从支付单带过来,保证两边一致
        orderUpdate.setTradeNo(tradeNo);
        orderUpdate.setPayTime(LocalDateTime.now());
        orderMapper.updateById(orderUpdate);

        log.info("[支付] 入账成功 payNo={} orderNo={} tradeNo={} amount={}",
                payNo, payment.getOrderNo(), tradeNo, expect);
    }
    private String nextPayNo() {
        return "P" + LocalDateTime.now().format(PAY_NO_FMT)
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }
    private String findSubject(OrderEntity order) {
        if (order == null || order.getId() == null) {
            return "体检套餐";
        }
        OrderItemEntity item = orderItemMapper.selectOne(new LambdaQueryWrapper<OrderItemEntity>()
                .eq(OrderItemEntity::getOrderId, order.getId())
                .orderByAsc(OrderItemEntity::getId)
                .last("limit 1"));
        if (item == null || !StringUtils.hasText(item.getPackageName())) {
            return "体检套餐";
        }
        String name = item.getPackageName().trim();
        return name.length() > 60 ? name.substring(0, 60) : name;
    }
}
