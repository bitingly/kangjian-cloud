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
 * 支付超时关单。
 *
 * 为什么需要它:
 *   下单时给了 30 分钟支付窗口(expire_time),但用户可能付完就关页面、或者干脆忘了付。
 *   这类订单如果不处理,会一直停在"待支付",用户以后还能付,但价格/库存可能已经变了。
 *
 * 三个设计点:
 *  ① 【条件更新】关单:UPDATE ... WHERE id=? AND status=0 AND pay_status=0
 *     万一用户刚好在这一刻支付成功,更新 0 行 —— 不会把已支付订单误关掉;
 *  ② 不扣号源也不用还号:号源在「约号」时才扣,未支付订单本来就没占号(下单只锁价格);
 *  ③ 分批处理(limit 200)+ 每分钟一轮,避免一次扫全表卡住数据库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderTimeoutService {

    private static final int BATCH_SIZE = 200;

    private final OrderMapper orderMapper;

    /** 应用启动 20 秒后开始,之后每 60 秒扫一次(可用 kj.pay.timeout-scan-ms 覆盖) */
    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "${kj.pay.timeout-scan-ms:60000}")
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
        for (OrderEntity order : expired) {
            OrderEntity update = new OrderEntity();
            update.setStatus(4);                        // 已取消
            update.setCancelReason("支付超时,系统自动关闭");

            // ★ 条件里再带一次 status/pay_status:防并发下把刚支付成功的单关掉
            int rows = orderMapper.update(update, new LambdaUpdateWrapper<OrderEntity>()
                    .eq(OrderEntity::getId, order.getId())
                    .eq(OrderEntity::getStatus, 0)
                    .eq(OrderEntity::getPayStatus, 0));
            if (rows > 0) {
                closed++;
                log.info("[订单] 超时关单 orderNo={} expireTime={}", order.getOrderNo(), order.getExpireTime());
            } else {
                log.info("[订单] 关单跳过(状态已变,可能刚支付成功) orderNo={}", order.getOrderNo());
            }
        }
        log.info("[订单] 超时关单扫描:待处理 {} 笔,实际关闭 {} 笔", expired.size(), closed);
    }
}