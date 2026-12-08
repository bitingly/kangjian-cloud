package com.kangjian.cloud.order.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** ZSet 延迟队列。领取只修改可见时间，数据库提交后才确认。 */
@Slf4j
@Service
public class OrderDelayQueue {

    private static final String QUEUE_KEY = "kj:order:delay";
    private static final long LEASE_MS = 60_000L;

    // 由 Redis 时钟计算租约。同一订单的后续领取一定产生更大的截止值。
    private static final DefaultRedisScript<List> CLAIM = new DefaultRedisScript<>("""
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local deadline = now + tonumber(ARGV[1])
            local due = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'LIMIT', 0, tonumber(ARGV[2]))
            if #due == 0 then return {} end
            for _, orderNo in ipairs(due) do
                redis.call('ZADD', KEYS[1], deadline, orderNo)
            end
            table.insert(due, 1, string.format('%.0f', deadline))
            return due
            """, List.class);

    // 旧消费者只能确认自己的租约，不能删除新消费者已重新领取的任务。
    private static final DefaultRedisScript<Long> ACK = new DefaultRedisScript<>("""
            local score = redis.call('ZSCORE', KEYS[1], ARGV[1])
            if score and tonumber(score) == tonumber(ARGV[2]) then
                return redis.call('ZREM', KEYS[1], ARGV[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String queueKey;

    @Autowired
    public OrderDelayQueue(StringRedisTemplate redis) {
        this(redis, QUEUE_KEY);
    }

    OrderDelayQueue(StringRedisTemplate redis, String queueKey) {
        this.redis = redis;
        this.queueKey = queueKey;
    }

    public record Claim(String orderNo, long leaseDeadline) {
    }

    public void push(String orderNo, long expireAtMillis) {
        try {
            redis.opsForZSet().addIfAbsent(queueKey, orderNo, expireAtMillis);
        } catch (RuntimeException e) {
            log.warn("[订单] 延迟队列入队失败,交给扫表兜底 orderNo={}", orderNo, e);
        }
    }

    /** 订单已在库中进入终态，主动移除队列任务。 */
    public void remove(String orderNo) {
        try {
            redis.opsForZSet().remove(queueKey, orderNo);
        } catch (RuntimeException e) {
            log.warn("[订单] 清理延迟队列失败 orderNo={}", orderNo, e);
        }
    }

    public List<Claim> claimDue(int limit) {
        return claimDue(limit, LEASE_MS);
    }

    List<Claim> claimDue(int limit, long leaseMs) {
        try {
            List<?> raw = redis.execute(CLAIM, List.of(queueKey), Long.toString(leaseMs), Integer.toString(limit));
            if (raw == null || raw.isEmpty()) {
                return List.of();
            }
            long deadline = Long.parseLong((String) raw.get(0));
            List<Claim> claims = new ArrayList<>(raw.size() - 1);
            for (int i = 1; i < raw.size(); i++) {
                claims.add(new Claim((String) raw.get(i), deadline));
            }
            return claims;
        } catch (RuntimeException e) {
            log.warn("[订单] 领取超时关单任务失败", e);
            return List.of();
        }
    }

    public void acknowledge(Claim claim) {
        try {
            redis.execute(ACK, List.of(queueKey), claim.orderNo(), Long.toString(claim.leaseDeadline()));
        } catch (RuntimeException e) {
            log.warn("[订单] 确认关单任务失败，租约到期后可重领 orderNo={}", claim.orderNo(), e);
        }
    }
}
