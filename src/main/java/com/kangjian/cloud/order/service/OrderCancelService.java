package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.RefundEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.mapper.RefundMapper;
import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.channel.RefundContext;
import com.kangjian.cloud.payment.channel.RefundResult;
import com.kangjian.cloud.payment.entity.PaymentEntity;
import com.kangjian.cloud.payment.mapper.PaymentMapper;
import com.kangjian.cloud.config.PayProperties;
import java.util.Map;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 取消订单。
 *
 * 允许取消的状态:
 *   0 待支付   → 直接取消,不动钱
 *   1 已支付   → 取消 + 标"已退款"(简化:真实项目要调支付渠道退款)
 *   2 已预约   → 先取消预约(还号)再取消订单
 * 不允许:3 已完成 / 4 已取消
 *
 * ★ 还号用条件更新 booked >= count,不会把号源减成负数
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCancelService {

    private final OrderMapper orderMapper;
    private final AppointmentMapper appointmentMapper;
    private final ScheduleMapper scheduleMapper;
    private final RefundMapper refundMapper;
    private final Map<String, PaymentChannel> channels;
    private final PayProperties payProperties;
    private final PaymentMapper paymentMapper;

    @Transactional(rollbackFor = Exception.class)
    public void cancel(String orderNo, String reason) {
        Long customerId = UserContext.getUserId();

        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }
        if (Integer.valueOf(4).equals(order.getStatus())) {
            throw new BizException("订单已取消,请勿重复操作");
        }
        if (Integer.valueOf(3).equals(order.getStatus())) {
            throw new BizException("已完成的订单不能取消");
        }

        // 已预约 → 先把预约取消并把号还回去
        AppointmentEntity appt = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderId, order.getId())
                .eq(AppointmentEntity::getStatus, 0)
                .last("limit 1"));
        if (appt != null) {
            AppointmentEntity apptUpdate = new AppointmentEntity();
            apptUpdate.setId(appt.getId());
            apptUpdate.setStatus(2);                       // 2 已取消
            apptUpdate.setCancelReason("订单取消,预约同步取消");
            appointmentMapper.updateById(apptUpdate);

            if (appt.getScheduleId() != null) {
                int rows = scheduleMapper.release(appt.getScheduleId(), 1);
                log.info("[订单] 取消预约归还号源 scheduleId={} rows={}", appt.getScheduleId(), rows);
            }
        }

        OrderEntity update = new OrderEntity();
        update.setId(order.getId());                       // ★ 必须设置,否则 WHERE id = null 会更新 0 行
        update.setStatus(4);                               // 4 已取消
        update.setCancelReason(reason == null || reason.isBlank() ? "用户主动取消" : reason.trim());
        if (Integer.valueOf(1).equals(order.getPayStatus())) {
            update.setPayStatus(2);                        // 2 已退款
            // ★ 记一条退款流水:真实项目这里要调支付渠道退款,并把渠道退款流水号存下来
            RefundEntity refund = new RefundEntity();
            String refundNo = "RF" + System.currentTimeMillis();
            refund.setRefundNo(refundNo);
            refund.setOrderId(order.getId());
            refund.setAmount(order.getPayAmount());
            refund.setReason(update.getCancelReason());

            // ★ 走渠道退款(mock 立即成功 / 支付宝调 alipay.trade.refund)
            PaymentChannel channel = channels.get(payProperties.getChannel());
            if (channel == null) {
                throw new BizException("支付渠道未配置,无法退款");
            }
            RefundResult result = channel.refund(RefundContext.builder()
                    .payNo(originalPaymentNo(order.getId()))
                    .refundNo(refundNo)
                    .amount(order.getPayAmount())
                    .reason(update.getCancelReason())
                    .build());
            if (!result.isSuccess()) {
                // 退款失败 → 抛异常 → 整个取消订单回滚(订单仍是已支付,用户可重试)
                throw new BizException("退款失败:" + result.getFailReason());
            }
            refund.setStatus(3);                       // 3 已退款
            refund.setRefundTime(java.time.LocalDateTime.now());
            refund.setTradeNo(result.getTradeNo());    // 渠道退款流水号
            refundMapper.insert(refund);
            log.info("[订单] 退款成功 orderNo={} amount={} 渠道流水={}", orderNo, order.getPayAmount(), result.getTradeNo());
            log.info("[订单] 已生成退款单 orderNo={} amount={}", orderNo, order.getPayAmount());
        }
        orderMapper.updateById(update);

        log.info("[订单] 取消成功 orderNo={} 原状态={} 是否已退款={}",
                orderNo, order.getStatus(), Integer.valueOf(1).equals(order.getPayStatus()));
    }

    /**
     * 取该订单【成功那笔】支付单的 pay_no。
     * ★ 退款要用 out_trade_no 定位原交易,所以必须是支付单号,不是订单号 ✗
     */
    private String originalPaymentNo(Long orderId) {
        PaymentEntity payment = paymentMapper.selectOne(
                new LambdaQueryWrapper<PaymentEntity>()
                        .eq(PaymentEntity::getOrderId, orderId)
                        .eq(PaymentEntity::getStatus, 1)
                        .orderByDesc(PaymentEntity::getId)
                        .last("limit 1"));
        if (payment == null) {
            throw new BizException("找不到该订单的支付记录,无法退款");
        }
        return payment.getPayNo();
    }
}