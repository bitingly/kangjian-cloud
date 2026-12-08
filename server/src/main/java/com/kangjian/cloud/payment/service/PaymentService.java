package com.kangjian.cloud.payment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.service.OrderDelayQueue;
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

    /** oms_payment.status:0 待支付 1 成功 2 已退款 */
    private static final int PAYMENT_PENDING = 0;

    /**
     * 原始报文落库长度上限。
     * raw_notify 是 TEXT(65535 字节),utf8mb4 下一个字符最多占 4 字节,16000 字符以内绝对安全;
     * 取 8000 留足余量。正常支付宝回调参数序列化后约 1~2KB,不会触发截断。
     */
    private static final int RAW_NOTIFY_MAX = 8000;

    /** 支付单号里的时间部分格式:yyyyMMddHHmmss */
    private static final DateTimeFormatter PAY_NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final Map<String, PaymentChannel> channels;
    private final PayProperties properties;
    private final PlatformTransactionManager transactionManager;
    /** 支付成功后把订单从超时延迟队列摘掉(避免到期被空扫一次) */
    private final OrderDelayQueue delayQueue;

    /**
     * 发起支付。本方法不能加 @Transactional。
     *
     * <p>prepay() 是同步 HTTP 调用(支付宝超时默认数秒),包在事务里等于占着一条 Hikari 连接等网络:
     * 支付宝一抖动,20 条连接被吃满,全站所有接口(包括不需要支付的首页)一起排队。
     * 所以按四段执行,与 RefundExecutor 的"远程调用夹在两段本地事务之间"是同一套思路:
     * 只读校验 → 落支付单 → 调渠道 → 只有需要落库时才开一个只含两次 update 的短事务。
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
        ctx.setPayNo(nextPayNo());
        ctx.setAmount(order.getPayAmount());
        ctx.setSubject(findSubject(order));
        ctx.setReturnUrl(properties.getAlipay().getReturnUrl());
        ctx.setNotifyUrl(properties.getAlipay().getNotifyUrl());

        // 必须在调渠道之前写库:否则异步通知可能带着一个库里还不存在的 payNo 回来,查不到支付单
        PaymentEntity payment = new PaymentEntity();
        payment.setPayNo(ctx.getPayNo());
        payment.setOrderId(order.getId());
        payment.setOrderNo(order.getOrderNo());
        payment.setChannel(properties.getChannel().toUpperCase(Locale.ROOT));
        payment.setAmount(order.getPayAmount());
        payment.setStatus(PAYMENT_PENDING);
        paymentMapper.insert(payment);

        PayResult result = channel.prepay(ctx);
        if (result.isDone()) {                                     // 渠道已直接给出结论(mock 就是这种)
            if (!Boolean.TRUE.equals(result.getSuccess())) {
                throw new BizException("支付失败");
            }
            // 支付单 + 订单两表必须原子,这是本方法唯一需要事务的地方
            // 主动发起支付成功(mock 渠道),没有"渠道回调报文"这种东西可留
            inTransaction(() -> markPaid(ctx.getPayNo(),
                    properties.getChannel().toUpperCase(Locale.ROOT) + System.currentTimeMillis(), null, null));
            return PayResult.done(true);
        }
        return result;
    }

    /** return_url 回调:回调参数里没有金额,也没有原始报文要留 */
    public boolean confirmPaid(String payNo, String tradeNoFromParam) {
        return confirmPaid(payNo, tradeNoFromParam, null, null);
    }

    /** 兼容旧调用方:没有报文可留时走这里 */
    public boolean confirmPaid(String payNo, String tradeNoFromParam, BigDecimal declaredAmount) {
        return confirmPaid(payNo, tradeNoFromParam, declaredAmount, null);
    }

    /**
     * 支付完成后确认结果(return_url / notify 都调它)。
     *
     * <p>核心原则是不信浏览器带回来的参数:return_url 上的 trade_status=TRADE_SUCCESS 可以手打,
     * 所以必须主动查单,以支付宝服务端的答复为准。
     *
     * <p>同样不加 @Transactional:两次远程查单在事务里跑,支付高峰时几百个 notify 并发就能占满连接池。
     * 并发安全由 markPaid 保证 —— 它在事务里重读支付单、重新判幂等与金额。
     *
     * @param declaredAmount 支付宝回调给的 total_amount(notify 才有)。
     *                       只用于交叉核对,真正和应付金额比的是主动查单查回的渠道实收金额。
     * @param rawNotify      原始回调报文(整个参数表的 JSON,notify 才有)。落库备查,
     *                       用于事后对账、客诉举证、异常重放;不入账不写。
     */
    public boolean confirmPaid(String payNo, String tradeNoFromParam, BigDecimal declaredAmount, String rawNotify) {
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

        // 用这笔支付单当初用的渠道,不是当前全局配置:配置从 alipay 改成 mock 之后,
        // 老订单回调会拿到 MockPaymentChannel,queryPaid() 永远 false,订单就永远确认不了支付
        PaymentChannel channel = resolveChannel(payment.getChannel());
        if (channel == null) {
            log.error("[支付] 支付渠道未配置 channel={} payNo={}", payment.getChannel(), payNo);
            return false;
        }

        boolean paid = channel.queryPaid(payNo);
        if (!paid) {
            log.warn("[支付] 查单未支付 payNo={}", payNo);
            return false;
        }

        // 拿不到(null)= 跳过这一层比对
        BigDecimal paidAmount = channel.queryPaidAmount(payNo);

        // 回调声明金额与渠道实收金额两边都有值就必须相等(防篡改 / 防串单)
        if (declaredAmount != null && paidAmount != null
                && declaredAmount.compareTo(paidAmount) != 0) {
            log.error("[支付] 回调金额与渠道实收金额不一致,拒绝入账 payNo={} 回调={} 实收={}",
                    payNo, declaredAmount, paidAmount);
            throw new BizException("支付金额与渠道实收金额不一致,已拒绝入账");
        }

        String tradeNo = StringUtils.hasText(tradeNoFromParam)
                ? tradeNoFromParam
                : "QUERY" + System.currentTimeMillis();
        // 实收金额传到 markPaid 做最后一道比对。入账才开事务,查单的网络耗时留在事务外
        inTransaction(() -> markPaid(payNo, tradeNo, paidAmount, rawNotify));
        // 入账已提交 → 订单不会再超时,主动从延迟队列摘掉,免得到期后被空扫一次。
        // 放在事务【外】:事务内摘掉后若回滚,队列里这笔单就没了,再也没人关它。
        // remove 内部已 catch,失败只 warn,不影响支付结果。
        delayQueue.remove(payment.getOrderNo());
        return true;
    }

    /**
     * 按支付单上记录的渠道取实现。支付单存大写(ALIPAY / MOCK),Spring 的 bean 名是小写。
     * 只有老数据 channel 为空时才退回当前配置,避免历史数据查不到渠道。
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
     * 把一段只写库的逻辑包进短事务。
     * 用 TransactionTemplate 而不是 @Transactional,是因为事务边界必须落在方法内部 ——
     * 外层方法还要先做远程调用,不能整体被事务包住。
     */
    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    /**
     * 支付成功处理 —— 全项目唯一把订单改成"已支付"的地方。
     *
     * <p>被三处调用:mock 渠道直接成功、return_url 主动查单成功、异步 notify。
     * 写三遍迟早有一处漏改,状态就脏了,所以入账只留这一个入口。
     *
     * <p>必须在事务中调用(inTransaction 或上层事务):"支付单置成功 + 订单置已支付"是两次 update,
     * 少一次就是"钱收了、单没变"或"单变了、支付单还是待支付"的对账黑洞。
     *
     * <p>幂等靠重读支付单状态;金额要过两道校验(明细见方法体),
     * 共同堵住"付 1 分钱、订单标已支付"的路径。
     *
     * @param rawNotify 原始回调报文。为 null 表示这次没有报文可留(主动支付成功 / return_url),
     *                  此时【不覆盖】已落库的报文 —— updateById 对 null 字段默认不参与 SQL。
     */
    private void markPaid(String payNo, String tradeNo, BigDecimal paidAmount, String rawNotify) {
        PaymentEntity payment = paymentMapper.selectOne(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getPayNo, payNo)
                .last("limit 1"));
        if (payment == null) {
            throw new BizException("支付单不存在");
        }

        // 支付宝会重复通知同一个结果,重复入账就是重复记账
        if (Integer.valueOf(1).equals(payment.getStatus())) {
            log.info("[支付] 重复入账请求,已忽略 payNo={}", payNo);
            return;
        }

        BigDecimal expect = payment.getAmount();
        if (expect == null || expect.signum() < 0) {
            log.error("[支付] 支付单金额非法,拒绝入账 payNo={} amount={}", payNo, expect);
            throw new BizException("支付金额异常,已拒绝入账");
        }

        // 第一道:渠道实收 vs 应付(只有调用方真的拿到实收金额时才校验)
        if (paidAmount != null && paidAmount.compareTo(expect) != 0) {
            log.error("[支付] 渠道实收金额与应付不一致,拒绝入账 payNo={} 应付={} 实收={}",
                    payNo, expect, paidAmount);
            throw new BizException("支付金额与订单应付金额不一致,已拒绝入账");
        }

        // 第二道:支付单金额 vs 订单应付金额。对不上说明数据被改过或串了单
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

        // 下面两次 update 必须同属一个事务
        PaymentEntity paymentUpdate = new PaymentEntity();
        paymentUpdate.setId(payment.getId());
        paymentUpdate.setStatus(1);
        paymentUpdate.setTradeNo(tradeNo);
        paymentUpdate.setNotifyTime(LocalDateTime.now());
        // 原始报文只在真拿到时才写:null 不参与 SQL,不会把 notify 落下的报文冲掉
        paymentUpdate.setRawNotify(truncateRaw(rawNotify));
        paymentMapper.updateById(paymentUpdate);

        OrderEntity orderUpdate = new OrderEntity();
        orderUpdate.setId(payment.getOrderId());
        orderUpdate.setStatus(1);
        orderUpdate.setPayStatus(1);
        orderUpdate.setPayChannel(payment.getChannel());   // 从支付单带过来,保证两边一致
        orderUpdate.setTradeNo(tradeNo);
        orderUpdate.setPayTime(LocalDateTime.now());
        orderMapper.updateById(orderUpdate);

        log.info("[支付] 入账成功 payNo={} orderNo={} tradeNo={} amount={}",
                payNo, payment.getOrderNo(), tradeNo, expect);
    }
    /**
     * 报文超长时截断。
     * 宁可留个开头,也不能让一次 INSERT 因为报文过长而失败 ——
     * 报文是事后佐证材料,不是业务数据,缺一截不影响对账和举证。
     */
    private String truncateRaw(String raw) {
        if (raw == null || raw.length() <= RAW_NOTIFY_MAX) {
            return raw;
        }
        log.warn("[支付] 回调报文超长,已截断至 {} 字符 原始长度={}", RAW_NOTIFY_MAX, raw.length());
        return raw.substring(0, RAW_NOTIFY_MAX) + "...[truncated]";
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
