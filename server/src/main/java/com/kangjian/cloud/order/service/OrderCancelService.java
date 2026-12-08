package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.RefundEntity;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.mapper.RefundMapper;
import com.kangjian.cloud.payment.channel.RefundResult;
import com.kangjian.cloud.payment.entity.PaymentEntity;
import com.kangjian.cloud.payment.mapper.PaymentMapper;
import com.kangjian.cloud.payment.service.RefundExecutor;
import com.kangjian.cloud.payment.service.RefundTask;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * 取消订单。
 * <p>
 * 允许取消的状态:
 * 0 待支付 → 直接取消;1 已支付 → 取消并退款;2 已预约 → 先退款再取消预约(还号)。
 * 3 已完成 / 4 已取消 / 5 退款中 不允许取消。
 * 还号使用条件更新 booked >= count,不会减成负数。
 * <p>
 * 本类不加 @Transactional,事务边界显式控制:
 * 1. 事务 A(prepare):校验订单 + 落一条 status=0 的退款单,只写库不调渠道;
 * 2. 事务外(doRefund):调渠道退款;失败则用小事务把退款单置 2 已驳回,订单仍为已支付;
 * 3. 事务 B(finishRefunded):退款单置 3 + 订单置已取消 + 取消预约还号。
 * 不能一个事务包到底:渠道退款不可逆,后续写库异常回滚会抹掉退款记录。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCancelService {

    private final OrderMapper orderMapper;
    private final AppointmentMapper appointmentMapper;
    private final ScheduleStockService scheduleStockService;
    private final RefundMapper refundMapper;
    private final PaymentMapper paymentMapper;
    /** 还券用(取消订单/退款成功时把本单核销的券改回未用) */
    private final CouponUserMapper couponUserMapper;
    private final RefundExecutor refundExecutor;
    private final PlatformTransactionManager transactionManager;
    /** 订单取消后从超时延迟队列摘掉(避免到期被空扫一次) */
    private final OrderDelayQueue delayQueue;

    /**
     * 取消订单(对外入口)。
     * 方法本身不开事务:远程退款夹在两个本地事务中间,必须由我们自己控边界。
     */
    public void cancel(String orderNo, String reason) {
        Long customerId = UserContext.getUserId();

        // ① 事务 A:校验 + 落"处理中"退款单(不调渠道)
        RefundTask task = tx().execute(status -> prepare(orderNo, customerId, reason));
        if (task == null) {
            // 未支付过:不涉及钱,事务 A 里已经取消完了。
            // 事务已提交 → 订单不会再超时,主动从延迟队列摘掉(放事务外,回滚时不会误删队列项)
            delayQueue.remove(orderNo);
            return;
        }

        // ② 事务外:调渠道退款(不可逆),失败时退款单已被置成 2 已驳回
        RefundResult result = refundExecutor.doRefund(task);
        if (result == null || !result.isSuccess()) {
            String msg = result == null || !StringUtils.hasText(result.getFailReason())
                    ? "渠道未受理" : result.getFailReason();
            // 订单没有被改过,仍然是已支付 → 用户重试即可(退款单号不变,渠道侧幂等)
            log.warn("[订单] 退款失败,订单保持已支付 orderNo={} 原因={}", orderNo, msg);
            throw new BizException("退款失败:" + msg + ",订单仍为已支付,请稍后重试");
        }

        // ③ 事务 B:退款单置 3 + 订单置已取消/已退款 + 取消预约还号
        String tradeNo = result.getTradeNo();
        tx().executeWithoutResult(status -> finishRefunded(task, tradeNo));
        // 事务 B 已提交 → 订单已取消,不会再超时,主动从延迟队列摘掉
        delayQueue.remove(orderNo);
    }

    /**
     * 事务 A:校验 + 需要退款时落一条 status=0(处理中)的退款单。
     *
     * @return 需要退款的任务;返回 null 表示这条订单不需要退款(未支付),且已经取消完毕
     */
    private RefundTask prepare(String orderNo, Long customerId, String reason) {
        // for update:同一订单的并发取消串行化,避免两个请求各建一条退款单 → 退两次钱
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1 for update"));
        if (order == null) {
            throw new BizException("订单不存在");
        }
        if (Integer.valueOf(4).equals(order.getStatus())) {
            throw new BizException("订单已取消,请勿重复操作");
        }
        if (Integer.valueOf(3).equals(order.getStatus())) {
            throw new BizException("已完成的订单不能取消");
        }
        if (Integer.valueOf(5).equals(order.getStatus())) {
            throw new BizException("订单正在退款处理中,请稍后刷新");
        }

        String cancelReason = StringUtils.hasText(reason) ? reason.trim() : "用户主动取消";

        // 已预约 → 记下【全部】有效预约,等钱退回来再一起取消(见 finishRefunded)。
        //   旧实现 limit 1 只取一张:一单多套餐时另一张预约会被漏掉 ——
        //   订单取消了但预约还在,号源白占着,用户手上还留着一张作废的预约单。
        //   已改约(3)的预约也要一起取消并还号,否则取消订单后用户还留着一次体检预约。
        // ---------- 没付过钱:直接取消,不动渠道 ----------
        if (!Integer.valueOf(1).equals(order.getPayStatus())) {
            List<AppointmentEntity> appts = lockActiveAppointments(order.getId());
            cancelAppointments(appts);

            OrderEntity update = new OrderEntity();
            update.setId(order.getId());                // 必须设置,否则 WHERE id = null 会更新 0 行
            update.setStatus(4);                        // 4 已取消
            update.setCancelReason(cancelReason);
            orderMapper.updateById(update);

            // 取消成功 → 把本单核销掉的优惠券还回去(和上面同一事务,券不会白丢)
            returnCoupon(order.getId());

            log.info("[订单] 取消成功(未支付,无需退款) orderNo={} 原状态={} 取消预约={} 张",
                    orderNo, order.getStatus(), appts.size());
            return null;
        }

        // ---------- 付过钱:退款,渠道和原支付单号都从【当初那笔支付单】取 ----------
        PaymentEntity payment = originalPayment(order.getId());
        String channelCode = payment.getChannel() == null
                ? null : payment.getChannel().trim().toLowerCase(Locale.ROOT);

        RefundEntity refund = latestRefund(order.getId());
        if (refund != null && Integer.valueOf(3).equals(refund.getStatus())) {
            throw new BizException("该订单已退款,请勿重复操作");
        }
        if (refund == null) {
            refund = new RefundEntity();
            refund.setRefundNo("RF" + System.currentTimeMillis());
            refund.setOrderId(order.getId());
            refund.setPayId(payment.getId());
            // 退的是"当初实付的钱":优先用支付单金额,历史数据才退回订单应付金额
            refund.setAmount(payment.getAmount() == null ? order.getPayAmount() : payment.getAmount());
            refund.setReason(cancelReason);
            refund.setStatus(0);                       // 0 处理中(表注释:0待审核)
            refundMapper.insert(refund);
            log.info("[订单] 已落退款单(处理中) orderNo={} refundNo={} 金额={}",
                    orderNo, refund.getRefundNo(), refund.getAmount());
        } else {
            // 上次退款失败(2)留下的记录:复用同一个退款号重试
            // refundNo = 渠道侧的 out_request_no(幂等键),重试不会重复退钱
            //   (audit_remark 里上一次的失败原因先留着,真失败了会被覆盖,成了就无所谓)
            RefundEntity retry = new RefundEntity();
            retry.setId(refund.getId());
            retry.setStatus(0);                        // 重新回到处理中
            retry.setReason(cancelReason);
            refundMapper.updateById(retry);
            refund.setStatus(0);
            refund.setReason(cancelReason);
            log.info("[订单] 复用上次失败的退款单重试 orderNo={} refundNo={}", orderNo, refund.getRefundNo());
        }

        return RefundTask.builder()
                .orderId(order.getId())
                .orderNo(order.getOrderNo())
                .payId(payment.getId())
                .payNo(payment.getPayNo())
                .channelCode(channelCode)
                .amount(refund.getAmount())
                .reason(cancelReason)
                .refundId(refund.getId())
                .refundNo(refund.getRefundNo())
                .build();
    }

    /** 该订单【全部】还没履约的预约(0 待体检 / 3 已改约);已完成(1)的不动 */
    private List<AppointmentEntity> lockActiveAppointments(Long orderId) {
        return appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderId, orderId)
                .in(AppointmentEntity::getStatus, 0, 3)
                .orderByAsc(AppointmentEntity::getId)
                .last("for update"));
    }

    /**
     * 事务 B:渠道已经退钱了,把本地记录一次性对齐(一个事务,要么全成要么全不成)
     */
    private void finishRefunded(RefundTask task, String tradeNo) {
        RefundEntity refundUpdate = new RefundEntity();
        refundUpdate.setId(task.getRefundId());
        refundUpdate.setStatus(3);                     // 3 已退款
        refundUpdate.setRefundTime(LocalDateTime.now());
        refundUpdate.setTradeNo(tradeNo);              // 渠道退款流水,对账用
        refundMapper.updateById(refundUpdate);

        // 事务 B 里重新查一遍,而不是用事务 A 的结果:两个事务之间预约可能已经变了
        //   (用户在这期间自己取消了预约),按最新状态取消才不会误伤已完成的体检。
        List<AppointmentEntity> appts = lockActiveAppointments(task.getOrderId());
        cancelAppointments(appts);

        OrderEntity orderUpdate = new OrderEntity();
        orderUpdate.setId(task.getOrderId());
        orderUpdate.setStatus(4);                      // 4 已取消
        orderUpdate.setPayStatus(2);                   // 2 已退款
        orderUpdate.setCancelReason(task.getReason());
        orderMapper.updateById(orderUpdate);

        // 退款成功 → 把本单核销掉的优惠券还回去(仍在事务 B 里,和订单状态一起提交)
        returnCoupon(task.getOrderId());

        log.info("[订单] 退款完成并取消订单 orderNo={} refundNo={} 金额={} 渠道流水={} 取消预约={} 张",
                task.getOrderNo(), task.getRefundNo(), task.getAmount(), tradeNo, appts.size());
    }

    /** 取消【全部】待履约预约 + 逐张还号(空列表直接跳过) */
    private void cancelAppointments(List<AppointmentEntity> appts) {
        for (AppointmentEntity appt : appts) {
            cancelAppointment(appt);
        }
    }

    /** 取消并归还锁定时读到的当前号源。 */
    private void cancelAppointment(AppointmentEntity appointment) {
        AppointmentEntity apptUpdate = new AppointmentEntity();
        apptUpdate.setStatus(2);                       // 2 已取消
        apptUpdate.setCancelReason("订单取消,预约同步取消");
        if (appointmentMapper.updateIfUnchanged(appointment, apptUpdate) == 0) {
            return;
        }

        Long scheduleId = appointment.getScheduleId();
        if (scheduleId != null) {
            // 事务 B 提交后才回补 Redis 余量,库回滚时不会凭空多号
            scheduleStockService.release(scheduleId, 1);
            log.info("[订单] 取消预约归还号源 scheduleId={}", scheduleId);
        }
    }

    /**
     * 还券:把【这笔订单】核销掉的 mkt_coupon_user 改回未用(status 0未用 / order_id / used_time 清空)。
     *
     * 必须由【已有本地事务】的调用方调用,自己不开事务:
     *      未支付取消 → 走事务 A(prepare),和"订单置已取消"一起提交;
     *      退款成功   → 走事务 B(finishRefunded),和"退款单置已退款 + 订单置已取消"一起提交。
     *   这里只做一条条件 UPDATE,不新开事务、不调渠道,退款流程结构一行没动。
     * 幂等:WHERE 带 status=1,重复取消/重试第二次命中 0 行,不会把券还两次。
     */
    private void returnCoupon(Long orderId) {
        if (orderId == null) {
            return;
        }
        int rows = couponUserMapper.releaseByOrder(orderId);
        if (rows > 0) {
            log.info("[订单] 取消订单归还优惠券 orderId={} rows={}", orderId, rows);
        }
    }

    /**
     * 取该订单【成功那笔】支付单。
     *
     * 一次查询同时拿到两样退款必需的东西:
     *     payNo   —— 支付宝的 out_trade_no(必须用支付单号,不是订单号)
     *     channel —— 当初付款的渠道(不能用全局配置 kj.pay.channel)
     */
    private PaymentEntity originalPayment(Long orderId) {
        PaymentEntity payment = paymentMapper.selectOne(
                new LambdaQueryWrapper<PaymentEntity>()
                        .eq(PaymentEntity::getOrderId, orderId)
                        .eq(PaymentEntity::getStatus, 1)
                        .eq(PaymentEntity::getReconcileRequired, false)
                        .orderByDesc(PaymentEntity::getId)
                        .last("limit 1"));
        if (payment == null) {
            throw new BizException("找不到该订单的支付记录,无法退款");
        }
        return payment;
    }

    /** 该订单最近一条退款单(有就复用,避免重复退款/退款单号撞唯一索引) */
    private RefundEntity latestRefund(Long orderId) {
        return refundMapper.selectOne(new LambdaQueryWrapper<RefundEntity>()
                .eq(RefundEntity::getOrderId, orderId)
                .orderByDesc(RefundEntity::getId)
                .last("limit 1"));
    }

    /** 显式事务模板:边界写在代码里,不靠注解(注解只能包住整个方法) */
    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }
}
