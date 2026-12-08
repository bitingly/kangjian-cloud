package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 支付超时关单。两条路并行:
 *
 * <p><b>① 延迟队列(主):</b>下单时把 (orderNo, expireTime) 写进 Redis ZSet,
 * 这里每 10 秒弹出一批到期的处理。正常情况下订单到期 10 秒内必被关掉。
 *
 * <p><b>② 扫表(兜底):</b>每 5 分钟按 expire_time 扫一遍。
 * 覆盖三种队列失效的场景 —— Redis 宕机期间下的单、入队失败的单、队列数据被误删的单。
 * 两套都走同一个 {@link #closeOne(String)},行为完全一致。
 *
 * <p><b>为什么关单必须带条件:</b>UPDATE ... WHERE status=0 AND pay_status=0。
 * 定时任务扫到超时单的那一刻,用户可能刚好付款成功 ——
 * 直接按 id 更新会把已付钱的订单关掉,钱收了单没了。
 * 让条件更新去裁决:影响行数为 0 说明状态已变,跳过就行。
 *
 * <p><b>为什么下单不扣号源:</b>用户还没付款,占了号会让别人约不到,
 * 超时关单还要把号还回去,容易漏。号源在「约号」时才扣,那里有扣减失败回滚整单的完整校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderTimeoutService {

    private static final int BATCH_SIZE = 200;

    /** 延迟队列单批上限:一次别取太多,避免一轮卡太久 */
    private static final int QUEUE_BATCH = 100;

    private final OrderMapper orderMapper;
    private final OrderDelayQueue delayQueue;

    /**
     * 消费延迟队列:每 10 秒一轮。
     * fixedDelay 而不是 fixedRate —— 上一轮跑完再等 10 秒,不会因为一轮变慢而堆积线程。
     */
    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "${kj.order.delay-poll-ms:10000}")
    public void consumeDelayQueue() {
        List<String> due = delayQueue.pollDue(QUEUE_BATCH);
        if (due.isEmpty()) {
            return;
        }
        int closed = 0;
        int retried = 0;
        for (String orderNo : due) {
            // ★ 每笔单独 try-catch:closeOne 抛异常(比如 DB 抖动)时若不隔离,
            //   整个循环会中断,同批后面那些【已经被 Lua 从队列删掉】的订单就再也没人处理,
            //   只能等 5 分钟后的扫表兜底 —— 队列的"准时"承诺静默失效。
            //   这里保证一笔失败不影响其他笔,失败的单独重入队。
            try {
                if (closeOne(orderNo)) {
                    closed++;
                }
                // 处理成功(含"状态已变/订单不存在"的正常跳过)→ 清掉重试计数,
                // 否则 Hash 里的 field 会随订单号无限累积
                delayQueue.clearRetry(orderNo);
            } catch (RuntimeException e) {
                retried++;
                log.warn("[订单] 关单异常,已重入队等待重试 orderNo={} err={}", orderNo, e.getMessage());
                // 重入队内部不抛异常;超过上限会打 ERROR 并返回 false,交给扫表兜底
                delayQueue.requeue(orderNo);
            }
        }
        log.info("[订单] 延迟队列消费:到期 {} 笔,实际关闭 {} 笔,失败重试 {} 笔,剩余积压 {}",
                due.size(), closed, retried, delayQueue.size());
    }

    /**
     * 扫表兜底:每 5 分钟一轮(可用 kj.pay.timeout-scan-ms 覆盖)。
     * 原来的间隔是 60 秒,换成延迟队列后没必要这么频繁了。
     */
    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "${kj.pay.timeout-scan-ms:300000}")
    public void closeExpiredOrders() {
        LocalDateTime now = LocalDateTime.now();

        List<OrderEntity> expired = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getStatus, 0)          // 待支付
                .eq(OrderEntity::getPayStatus, 0)       // 未收到钱
                .lt(OrderEntity::getExpireTime, now)    // 已过支付期限
                .last("limit " + BATCH_SIZE));

        if (expired.isEmpty()) {
            return;
        }

        int closed = 0;
        int failed = 0;
        for (OrderEntity order : expired) {
            // 同样要隔离异常:一笔失败不能中断整批,否则剩下 199 笔要等下一轮(5 分钟后)。
            // 这里【不重入队】:订单号来自 DB 而不是队列,重入队会和队列里可能还存在的
            // 同一笔单重复;扫表本身就是兜底,下一轮自然会再扫到它。
            try {
                if (closeOne(order.getOrderNo())) {
                    closed++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("[订单] 扫表关单异常,留待下一轮 orderNo={} err={}",
                        order.getOrderNo(), e.getMessage());
            }
        }
        log.info("[订单] 超时关单扫描(兜底):待处理 {} 笔,实际关闭 {} 笔,失败 {} 笔",
                expired.size(), closed, failed);
    }

    /**
     * 关一笔单(两条路共用的唯一入口)。
     *
     * @return true 表示这次真的关掉了;false 表示状态已变(刚支付/已取消)或订单不存在
     */
    boolean closeOne(String orderNo) {
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .last("limit 1"));
        if (order == null) {
            // 队列里的脏数据(下单事务回滚了):直接丢弃,不用报错
            log.debug("[订单] 关单跳过(订单不存在,丢弃脏数据) orderNo={}", orderNo);
            return false;
        }

        OrderEntity update = new OrderEntity();
        update.setStatus(4);                        // 已取消
        update.setCancelReason("支付超时,系统自动关闭");

        // 条件里再带一次 status/pay_status:防并发下把刚支付成功的单关掉
        int rows = orderMapper.update(update, new LambdaUpdateWrapper<OrderEntity>()
                .eq(OrderEntity::getId, order.getId())
                .eq(OrderEntity::getStatus, 0)
                .eq(OrderEntity::getPayStatus, 0));
        if (rows > 0) {
            log.info("[订单] 超时关单 orderNo={} expireTime={}", orderNo, order.getExpireTime());
            return true;
        }
        log.info("[订单] 关单跳过(状态已变,可能刚支付成功) orderNo={}", orderNo);
        return false;
    }
}
