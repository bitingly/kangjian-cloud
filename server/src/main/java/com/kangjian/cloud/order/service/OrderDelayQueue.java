package com.kangjian.cloud.order.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 订单超时关单的延迟队列(Redis ZSet 实现)。
 *
 * <p>不用 JDK 的 DelayQueue:它是进程内的,多实例各有一份会重复消费、重启即丢、
 * 10 万笔订单就是 10 万个堆节点。ZSet 的 score 存到期时间戳,取任务就是
 * {@code ZRANGEBYSCORE 0 now},天然按时间排序,且 Redis 持久化保证重启不丢。
 *
 * <p>取任务写成一段 Lua:「取出来」和「删掉」必须原子。分两步做的话,
 * 两个实例会拿到同一批订单、重复关单。
 *
 * <p>本队列负责"准时"(到期 10 秒内触发),扫表负责兜底
 * (入队失败、Redis 宕机期间下的单)。两者互补,不是替代。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderDelayQueue {

    /** ZSet key:member = orderNo,score = 到期时间戳(毫秒) */
    private static final String QUEUE_KEY = "kj:order:delay";

    /**
     * 原子弹出到期的订单号。
     * KEYS[1] = 队列 key;ARGV[1] = 当前时间戳;ARGV[2] = 单批上限。
     */
    private static final DefaultRedisScript<List> POP_DUE;

    static {
        POP_DUE = new DefaultRedisScript<>();
        POP_DUE.setResultType(List.class);
        POP_DUE.setScriptText(
                "local due = redis.call('ZRANGEBYSCORE', KEYS[1], 0, ARGV[1], 'LIMIT', 0, tonumber(ARGV[2]))\n" +
                        "if #due > 0 then\n" +
                        "  redis.call('ZREM', KEYS[1], unpack(due))\n" +
                        "end\n" +
                        "return due");
    }

    private final StringRedisTemplate redis;

    /**
     * 下单成功后入队。
     *
     * <p>刻意不等事务提交后再写:即使事务回滚、队列里多一条脏数据,
     * 消费时按 orderNo 查不到订单直接丢弃即可,脏数据会自愈。
     * 反之若等 afterCommit 再写,应用在这中间挂掉就永远没人关这笔单。
     */
    public void push(String orderNo, long expireAtMillis) {
        try {
            redis.opsForZSet().add(QUEUE_KEY, orderNo, expireAtMillis);
        } catch (RuntimeException e) {
            // 入队失败不影响下单:扫表任务会兜底
            log.warn("[订单] 延迟队列入队失败,交给扫表兜底 orderNo={} err={}", orderNo, e.getMessage());
        }
    }

    /** 订单已支付/已取消时主动出队,避免到期后被无谓地扫一次 */
    public void remove(String orderNo) {
        try {
            redis.opsForZSet().remove(QUEUE_KEY, orderNo);
        } catch (RuntimeException e) {
            log.warn("[订单] 延迟队列出队失败 orderNo={} err={}", orderNo, e.getMessage());
        }
    }

    /** 取出并删除到期的订单号(原子),最多 limit 条 */
    @SuppressWarnings("unchecked")
    public List<String> pollDue(int limit) {
        try {
            List<String> due = redis.execute(POP_DUE, Collections.singletonList(QUEUE_KEY),
                    String.valueOf(System.currentTimeMillis()), String.valueOf(limit));
            return due == null ? Collections.emptyList() : due;
        } catch (RuntimeException e) {
            log.warn("[订单] 延迟队列取任务失败 err={}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /** 当前积压数量(排查用) */
    public long size() {
        try {
            Long n = redis.opsForZSet().zCard(QUEUE_KEY);
            return n == null ? 0L : n;
        } catch (RuntimeException e) {
            return 0L;
        }
    }
}
