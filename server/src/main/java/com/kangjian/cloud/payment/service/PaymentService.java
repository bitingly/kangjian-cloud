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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {

    /**
     * 订单状态:已支付态(1 已支付待约号 / 2 已预约待体检 / 3 已完成)之外的"待支付"= 0。
     * oms_payment.status:0 待支付 1 成功 2 已退款。
     */
    private static final int PAYMENT_PENDING = 0;

    /** 支付单号里的时间部分格式:yyyyMMddHHmmss */
    private static final DateTimeFormatter PAY_NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final Map<String, PaymentChannel> channels;
    private final PayProperties properties;
    private final PlatformTransactionManager transactionManager;

    /**
     * 发起支付。
     *
     * ★ 本方法【不能】加 @Transactional。
     *   prepay() 是同步 HTTP 调用(支付宝超时默认数秒),包在事务里就等于
     *   "占着一条 Hikari 连接等网络":支付宝一抖动,20 条连接被吃满,
     *   全站所有接口(包括不需要支付的首页)一起排队。
     *
     * 因此按下面四段执行,和 RefundExecutor 的"远程调用夹在两段本地事务之间"同一套思路:
     *   ① 只读校验 —— 不开事务,查完连接立即归还
     *   ② 落支付单 —— 单条 insert 自动提交,不占连接
     *   ③ 调渠道 —— 纯网络,无事务
     *   ④ 渠道直接给结论(mock / 部分渠道同步返回成功)—— 才开一个只含两次 update 的短事务
     */
    public PayResult pay(String orderNo) {
        // ① 只读校验:订单归属 + 幂等 + 状态机
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getCustomerId, UserContext.getUserId())
                .eq(OrderEntity::getOrderNo, orderNo)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }
        // 已支付直接返回"已完成",渠道已经不需要了
        if (Integer.valueOf(1).equals(order.getPayStatus())) {
            return PayResult.done(true);
        }
        if (!Integer.valueOf(0).equals(order.getStatus())) {
            throw new BizException("当前订单状态不能支付");
        }

        // 渠道先解析:配置错了要在写库之前就失败,别留一条无主的支付单
        PaymentChannel channel = resolveChannel(properties.getChannel());
        if (channel == null) {
            throw new BizException("支付渠道未配置");
        }

        PayContext ctx = new PayContext();
        ctx.setPayNo(nextPayNo());                       // 新生成支付单号
        ctx.setAmount(order.getPayAmount());             // 从订单取
        ctx.setSubject(findSubject(order));
        ctx.setReturnUrl(properties.getAlipay().getReturnUrl());
        ctx.setNotifyUrl(properties.getAlipay().getNotifyUrl());

        // ② 先落支付单:必须在调渠道之前写库,
        //    否则异步通知可能带着一个库里还不存在的 payNo 回来,查不到支付单就没法入账
        PaymentEntity payment = new PaymentEntity();
        payment.setPayNo(ctx.getPayNo());
        payment.setOrderId(order.getId());
        payment.setOrderNo(order.getOrderNo());
        payment.setChannel(properties.getChannel().toUpperCase(Locale.ROOT));
        payment.setAmount(order.getPayAmount());
        payment.setStatus(PAYMENT_PENDING);
        paymentMapper.insert(payment);

        // ③ 调渠道:无事务、无数据库连接
        PayResult result = channel.prepay(ctx);
        if (result.isDone()) {                                    // 渠道已直接给出结论(mock 就是这种)
            if (!Boolean.TRUE.equals(result.getSuccess())) {       // 判空安全,别用 == true
                throw new BizException("支付失败");
            }
            // ④ 入账:支付单 + 订单两表必须原子,这是本方法唯一需要事务的地方
            inTransaction(() -> markPaid(ctx.getPayNo(),
                    properties.getChannel().toUpperCase(Locale.ROOT) + System.currentTimeMillis(), null));
            return PayResult.done(true);
        }
        return result;
    }

    /**
     * 支付完成后确认结果(return_url 回调,不带回调里的金额)。
     * 等价于 confirmPaid(payNo, tradeNo, null) —— 回调没带金额就跳过"回调金额"那一层核对。
     */
    public boolean confirmPaid(String payNo, String tradeNoFromParam) {
        return confirmPaid(payNo, tradeNoFromParam, null);
    }

    /**
     * 支付完成后确认结果(return_url / notify 都调它)。
     *
     * 核心原则:【不信浏览器带回来的参数】
     *   return_url 上的 trade_status=TRADE_SUCCESS 是可以手打的 
     *   所以这里必须【主动查单】,以支付宝服务端的答复为准 ✓
     *
     * @param declaredAmount 支付宝回调里给的 total_amount(notify 才有;return_url 传 null)。
     *                       它只做【交叉核对】:真正拿去和应付金额比的是主动查单查回来的
     *                       "渠道实收金额"。传 null = 回调没给金额,跳过这一层。
     * 返回 true = 已支付(会顺带入账)
     *
     * ★ 同样不加 @Transactional:queryPaid / queryPaidAmount 两次远程查单在事务里跑,
     *   支付高峰时几百个 notify 并发就能把连接池占满。这里只在最后 markPaid 那一段开短事务。
     *   并发安全由 markPaid 内部保证:它在事务里重读支付单、重新判幂等与金额,
     *   所以"先查单后开事务"不会导致重复入账。
     */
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

        // 用【这笔支付单当初用的渠道】,不是当前全局配置 kj.pay.channel:
        //   配置从 alipay 改成 mock 之后,老订单回来回调会拿到 MockPaymentChannel
        //   → queryPaid() 永远 false → 订单永远确认不了支付
        PaymentChannel channel = resolveChannel(payment.getChannel());
        if (channel == null) {
            log.error("[支付] 支付渠道未配置 channel={} payNo={}", payment.getChannel(), payNo);
            return false;
        }

        // 主动查单
        boolean paid = channel.queryPaid(payNo);
        if (!paid) {
            log.warn("[支付] 查单未支付 payNo={}", payNo);
            return false;
        }

        // 渠道实收金额:查单成功且已支付才拿得到;拿不到(null)= 跳过这一层比对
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
        // 实收金额一路传到 markPaid,由它做"实收 vs 应付"的最后一道比对。
        // 入账才开事务:只包住这两次 update,查单的网络耗时留在事务外
        inTransaction(() -> markPaid(payNo, tradeNo, paidAmount));
        return true;
    }
    /**
     * 按【支付单上记录的渠道】取渠道实现。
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

    /**
     * 把一段只写库的逻辑包进短事务(REQUIRED:已在事务中则直接加入)。
     * 用 TransactionTemplate 而不是 @Transactional,是因为事务边界必须落在方法【内部】——
     * 外面那层方法还要先做远程调用,不能整体被事务包住。
     */
    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    /**
     * 支付成功处理 —— 全项目【唯一】把订单改成"已支付"的地方。
     *
     * 它被 3 个地方调用:① mock 渠道直接成功 ② return_url 主动查单成功 ③ 异步 notify。
     * 写三遍 = 迟早有一处漏改,状态就脏了,所以入账只有这一个入口。
     *
     * 幂等:支付宝会重复通知同一个结果,重复入账 = 重复记账,所以进来先看支付单状态。
     * 业务校验:入账前必须核对金额。
     * <p>
     * ★ 必须在事务中调用(由 inTransaction 或上层事务保证):
     *   里面的"支付单置成功 + 订单置已支付"是两次 update,少一次就是
     *   "钱收了、单没变"或"单变了、支付单还是待支付"的对账黑洞。
     * <p>
     * @param paidAmount 渠道回传的实收金额:
     *                   - 非 null:先比对"渠道实收 vs 订单应付",不一致则拒绝入账;
     *                   - null(mock 或渠道查不到):退化为"支付单金额合法且等于订单应付金额"。
     * 两条校验共同堵住"付 1 分钱、订单标已支付"的路径。
     */
    private void markPaid(String payNo, String tradeNo, BigDecimal paidAmount) {
        // ① 查支付单
        PaymentEntity payment = paymentMapper.selectOne(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getPayNo, payNo)
                .last("limit 1"));
        if (payment == null) {
            throw new BizException("支付单不存在");
        }

        // ② 幂等:已经是成功状态就直接返回,不重复入账
        if (Integer.valueOf(1).equals(payment.getStatus())) {
            log.info("[支付] 重复入账请求,已忽略 payNo={}", payNo);
            return;
        }

        // ③ 金额校验:该收多少,记录里必须是多少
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
