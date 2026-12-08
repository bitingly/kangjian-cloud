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
 *
 * <p><b>失败重试</b>:弹出是"取出来就删",消费方处理失败时这笔单已经不在队列里了。
 * 所以提供 {@link #requeue(String)} 延迟重入队并累计次数,超过 {@value #MAX_RETRY} 次
 * 就放弃重试、只留 ERROR 日志等扫表兜底 —— 既不静默丢任务,也不会让坏数据无限空转。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderDelayQueue {

    /** ZSet key:member = orderNo,score = 到期时间戳(毫秒) */
    private static final String QUEUE_KEY = "kj:order:delay";

    /** Hash key:field = orderNo,value = 已重试次数。成功关单后由调用方清掉 */
    private static final String RETRY_KEY = "kj:order:delay:retry";

    /** 重试退避:失败后隔多久再试(毫秒) */
    private static final long RETRY_DELAY_MS = 60_000L;

    /** 重试上限:超过就不再重入队,只留 ERROR 日志等扫表兜底,避免无限重试 */
    private static final int MAX_RETRY = 3;

    /**
     * 原子弹出到期的订单号。
     * KEYS[1] = 队列 key;ARGV[1] = 当前时间戳;ARGV[2] = 单批上限。
     */
    private static final DefaultRedisScript<List> POP_DUE;

    /**
     * 重入队 + 计数,原子。
     * KEYS[1] = 队列 key;KEYS[2] = 重试计数 Hash;
     * ARGV[1] = orderNo;ARGV[2] = 下次到期时间戳;ARGV[3] = 重试上限。
     * 返回 1 = 已重入队;0 = 超过上限,放弃重试。
     *
     * <p>为什么必须原子:HINCRBY 和 ZADD 分两步做的话,计数加了但入队失败,
     * 这笔单就既丢了任务又多占一次重试额度。放在一个脚本里要么都成要么都不成。
     */
    private static final DefaultRedisScript<Long> REQUEUE;

    static {
        POP_DUE = new DefaultRedisScript<>();
        POP_DUE.setResultType(List.class);
        POP_DUE.setScriptText(
                "local due = redis.call('ZRANGEBYSCORE', KEYS[1], 0, ARGV[1], 'LIMIT', 0, tonumber(ARGV[2]))\n" +
                        "if #due > 0 then\n" +
                        "  redis.call('ZREM', KEYS[1], unpack(due))\n" +
                        "end\n" +
                        "return due");

        REQUEUE = new DefaultRedisScript<>();
        REQUEUE.setResultType(Long.class);
        REQUEUE.setScriptText(
                "local n = redis.call('HINCRBY', KEYS[2], ARGV[1], 1)\n" +
                        "if n > tonumber(ARGV[3]) then\n" +
                        // 超过上限:把计数清掉(不留脏 field),并不重入队
                        "  redis.call('HDEL', KEYS[2], ARGV[1])\n" +
                        "  return 0\n" +
                        "end\n" +
                        "redis.call('ZADD', KEYS[1], tonumber(ARGV[2]), ARGV[1])\n" +
                        "return 1");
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

    /**
     * 处理失败时延迟重入队,并累计重试次数。
     *
     * <p><b>为什么需要它</b>:{@link #pollDue(int)} 是「取出来就删」的原子操作。
     * 消费方处理某笔订单时抛异常(比如 DB 抖动),这笔单已经不在队列里了 ——
     * 不重入队的话它只能等 5 分钟后的扫表兜底,队列的「准时」承诺静默失效。
     *
     * <p>重试有上限({@value #MAX_RETRY} 次):超过就不再重入队,只打 ERROR 日志,
     * 留给扫表兜底。无限重试会让一笔坏数据永远卡在队列里空转。
     *
     * <p>本方法不抛异常:重入队本身失败(如 Redis 抖动)也不能影响同批其他订单的处理。
     *
     * @return true = 已重入队等待重试;false = 超过上限或重入队失败,交由扫表兜底
     */
    public boolean requeue(String orderNo) {
        try {
            Long ok = redis.execute(REQUEUE, List.of(QUEUE_KEY, RETRY_KEY),
                    orderNo,
                    String.valueOf(System.currentTimeMillis() + RETRY_DELAY_MS),
                    String.valueOf(MAX_RETRY));
            boolean requeued = ok != null && ok == 1L;
            if (!requeued) {
                log.error("[订单] 关单失败且重试已达上限({} 次),不再重入队,交给扫表兜底 orderNo={}",
                        MAX_RETRY, orderNo);
            }
            return requeued;
        } catch (RuntimeException e) {
            log.error("[订单] 关单失败后重入队也失败,交给扫表兜底 orderNo={} err={}", orderNo, e.getMessage());
            return false;
        }
    }

    /**
     * 清掉重试计数(关单成功 / 确认无需处理后调用)。
     *
     * <p>不清的话 Hash 里的 field 会一直留着:订单号是唯一的,长期累积就是内存泄漏。
     * 失败不影响主流程 —— 最坏是下次失败时多算一次重试次数。
     */
    public void clearRetry(String orderNo) {
        try {
            redis.opsForHash().delete(RETRY_KEY, orderNo);
        } catch (RuntimeException e) {
            log.warn("[订单] 清理重试计数失败 orderNo={} err={}", orderNo, e.getMessage());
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
