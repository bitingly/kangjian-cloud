package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/** 超时任务由 Redis 触发，MySQL 扫描负责恢复未入队或 Redis 中丢失的任务。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderTimeoutService {
    private static final int BATCH_SIZE = 200;
    private static final int QUEUE_BATCH = 100;

    private enum Outcome { CLOSED, SKIPPED, NOT_DUE }

    private final OrderMapper orderMapper;
    private final OrderDelayQueue delayQueue;
    private final CouponUserMapper couponUserMapper;
    private final TransactionTemplate transactions;
    private final MeterRegistry meters;

    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "${kj.order.delay-poll-ms:10000}")
    public void consumeDelayQueue() {
        for (OrderDelayQueue.Claim claim : delayQueue.claimDue(QUEUE_BATCH)) {
            Outcome outcome = process(claim.orderNo(), "queue");
            if (outcome == Outcome.CLOSED || outcome == Outcome.SKIPPED) {
                delayQueue.acknowledge(claim);
            }
        }
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "${kj.pay.timeout-scan-ms:300000}")
    public void closeExpiredOrders() {
        var orders = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .select(OrderEntity::getOrderNo)
                .eq(OrderEntity::getStatus, 0)
                .eq(OrderEntity::getPayStatus, 0)
                .le(OrderEntity::getExpireTime, LocalDateTime.now())
                .orderByAsc(OrderEntity::getExpireTime, OrderEntity::getId)
                .last("limit " + BATCH_SIZE));
        for (OrderEntity order : orders) {
            process(order.getOrderNo(), "scan");
        }
    }

    private Outcome process(String orderNo, String source) {
        Outcome result;
        try {
            result = transactions.execute(status -> closeOne(orderNo));
        } catch (RuntimeException e) {
            meters.counter("kj.order.timeout", "source", source, "outcome", "failed").increment();
            log.warn("[订单] 超时关单失败，等待下次领取或扫描 orderNo={} source={}", orderNo, source, e);
            return null;
        }
        String outcome = switch (result) {
            case CLOSED -> "closed";
            case SKIPPED -> "skipped";
            case NOT_DUE -> "not_due";
        };
        meters.counter("kj.order.timeout", "source", source, "outcome", outcome).increment();
        return result;
    }

    private Outcome closeOne(String orderNo) {
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo));
        if (order == null || !Integer.valueOf(0).equals(order.getStatus())
                || !Integer.valueOf(0).equals(order.getPayStatus()) || order.getExpireTime() == null) {
            return Outcome.SKIPPED;
        }
        LocalDateTime now = LocalDateTime.now();
        if (order.getExpireTime().isAfter(now)) {
            return Outcome.NOT_DUE;
        }
        OrderEntity update = new OrderEntity();
        update.setStatus(4);
        update.setCancelReason("支付超时,系统自动关闭");
        int rows = orderMapper.update(update, new LambdaUpdateWrapper<OrderEntity>()
                .eq(OrderEntity::getId, order.getId())
                .eq(OrderEntity::getStatus, 0)
                .eq(OrderEntity::getPayStatus, 0)
                .le(OrderEntity::getExpireTime, now));
        if (rows == 0) {
            return Outcome.SKIPPED;
        }
        if (order.getCouponId() != null) {
            couponUserMapper.releaseByOrder(order.getId());
        }
        return Outcome.CLOSED;
    }
}
