package com.kangjian.cloud.product.schedule.service;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 号源库存的 Redis 预扣层:先把请求挡在 Redis,再由 MySQL 条件更新做最终裁决。
 *
 * <pre>
 *   key                        value               TTL
 *   kj:schedule:stock:{id}     剩余号数(整数)      到体检日次日 00:00(最短 1 小时)
 * </pre>
 *
 * <p><b>为什么是"预扣 + 兜底",不是"Redis 扣完就算数":</b>
 * Redis 的 MULTI/EXEC 不支持回滚、Lua 脚本也只保证"要么全执行要么不执行",一旦进程崩在
 * "扣了 Redis、还没写库"的中间态,Redis 里的数就永久错了。所以这里只把 Redis 当【挡板】:
 * 挡住绝大多数明显没号的请求,把并发压在 MySQL 前面;真正的扣减仍由
 * {@link ScheduleMapper#book} 的条件更新完成 —— 那条 SQL 才是"绝不超卖"的依据。
 *
 * <p><b>四种结果必须分清,少一种就会出错:</b>
 * <ol>
 *   <li>预扣成功(返回剩余号数) → 必须再走库;库没扣成要回补 Redis</li>
 *   <li>余量不足(返回 -1) → 直接拒绝;偏小的情况靠读排期时的 warmUp 覆盖校准</li>
 *   <li>未预热(返回 -2) → 直接走库,这里不预热:预热只在读排期时做,那里才拿得到准确值</li>
 *   <li>Redis 异常 → 熔断 30 秒,期间全部直连 DB,业务照常</li>
 * </ol>
 *
 * <p><b>补偿的两个方向:</b>
 * 扣了 Redis 但库里没扣成 → 立刻 INCRBY 补回;
 * 库里扣成了但整个事务回滚(比如后面插预约单失败) → 注册 afterCompletion(ROLLED_BACK) 补回。
 * 反过来"还号"是库先加成功、等事务提交后才 INCRBY,避免库回滚了 Redis 已经加过。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleStockService {

    /* ==================== key 与常量 ==================== */

    /** 号源余量前缀。kj = 康检,和套餐缓存同一命名空间 */
    private static final String STOCK_KEY_PREFIX = "kj:schedule:stock:";

    /** 体检日过完就没有预约价值了,key 最多留到次日零点 */
    private static final Duration MIN_TTL = Duration.ofHours(1);

    /** Redis 故障后的熔断窗口,与套餐缓存保持一致:30 秒内不再尝试,避免每个请求白等连接超时 */
    private static final long REDIS_BREAKER_MS = 30_000L;

    /** 与改造前的文案保持一致,前端不用改 */
    private static final String SOLD_OUT_MSG = "该时段已约满,请换一个时段";

    /**
     * 原子预扣脚本。
     *
     * <p>为什么必须用 Lua:GET 完再 DECRBY 是两条命令,中间可能被别的请求插进来,
     * 两个线程都读到 1、都扣成功,就超卖了。Lua 在 Redis 里单线程执行,判断与扣减之间不会被打断。
     *
     * <p>返回值:剩余号数(>= 0) / -1 余量不足 / -2 key 不存在(未预热或已过期)
     */
    private static final DefaultRedisScript<Long> DEDUCT_SCRIPT = new DefaultRedisScript<>("""
            local stock = redis.call('GET', KEYS[1])
            if not stock then
                return -2
            end
            if tonumber(stock) < tonumber(ARGV[1]) then
                return -1
            end
            return redis.call('DECRBY', KEYS[1], ARGV[1])
            """, Long.class);

    /**
     * 回补脚本:只有 key 还在时才加。
     * 直接 INCRBY 会把一个已经过期/从没预热的 key 凭空创建出来,值恰好是本次补的数,
     * 之后所有请求都会按这个假余量放行 —— 那才是真的超卖。
     */
    private static final DefaultRedisScript<Long> GIVE_BACK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
                return redis.call('INCRBY', KEYS[1], ARGV[1])
            end
            return -1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ScheduleMapper scheduleMapper;

    /** Redis 熔断截止时间戳(毫秒):时间没到就完全跳过 Redis,直接走库 */
    private volatile long redisSkipUntil = 0L;

    /* ==================== 对外 API ==================== */

    /**
     * 扣号源。成功即表示库里已经扣掉;失败抛业务异常,调用方不用判返回值。
     * 必须在事务内调用(调用方都带 @Transactional),否则"库成功但后续回滚"时无法补偿。
     */
    public void deduct(Long scheduleId, int count) {
        if (scheduleId == null) {
            throw new BizException("号源不存在");
        }
        if (count <= 0) {
            throw new BizException("扣减数量必须大于 0");
        }

        DeductState state = preDeduct(scheduleId, count);

        if (state == DeductState.SOLD_OUT) {
            // 这里不再回源"确认"一次:并发下多个线程同时拿到旧的库余量、各自重建 key,
            // 会让 Redis 比库偏大(实测 200 线程抢 100 个号会剩 1),之后每个请求都要多走一次库。
            // 正常链路里 Redis 与库是严格同步的(扣成功必扣库、库失败必回补),余量不足基本就是真不足;
            // 万一因 Redis 故障导致回补失败、值偏小,用户刷新一次选时段页就会触发 warmUp 覆盖校准。
            log.info("[号源] 预扣拒绝(余量不足) scheduleId={} count={}", scheduleId, count);
            throw new BizException(SOLD_OUT_MSG);
        }

        int rows;
        try {
            rows = scheduleMapper.book(scheduleId, count);
        } catch (RuntimeException e) {
            // 库这一层直接抛了(连接断/超时),Redis 的预扣得还回去,否则这个号永远卖不掉
            if (state == DeductState.PRE_DEDUCTED) {
                giveBack(scheduleId, count);
            }
            throw e;
        }

        if (rows == 0) {
            // 预扣通过但库没扣成:停诊、容量被管理端改小、或本来就没预热。
            // 前面多扣的那一份必须补回,不然 Redis 会越跑越少
            if (state == DeductState.PRE_DEDUCTED) {
                giveBack(scheduleId, count);
            }
            log.info("[号源] 库扣减 0 行 scheduleId={} count={} 预扣状态={}", scheduleId, count, state);
            throw new BizException(SOLD_OUT_MSG);
        }

        if (state == DeductState.PRE_DEDUCTED) {
            // 库扣成功,但本事务还可能因为后续步骤失败而回滚 —— 那时 booked 会退回去,Redis 也得退
            onRollback(() -> giveBack(scheduleId, count));
        }
        log.info("[号源] 扣减成功 scheduleId={} count={} 预扣={}", scheduleId, count, state);
    }

    /**
     * 还号(取消预约 / 改约还旧号 / 订单退款)。
     * 库先加,事务提交后才动 Redis:顺序反过来的话,库一旦回滚,Redis 里就凭空多出号来。
     */
    public void release(Long scheduleId, int count) {
        if (scheduleId == null || count <= 0) {
            return;
        }
        int rows = scheduleMapper.release(scheduleId, count);
        if (rows == 0) {
            // 库没加成功(号源不存在 / booked 已经小于 count),Redis 更不能加
            log.info("[号源] 还号 0 行,跳过回补 scheduleId={} count={}", scheduleId, count);
            return;
        }
        onCommit(() -> giveBack(scheduleId, count));
        log.info("[号源] 还号成功 scheduleId={} count={} (Redis 待提交后回补)", scheduleId, count);
    }

    /**
     * 预热:把 DB 里的真实余量写进 Redis。
     * 只在"读排期"链路上调用 —— 那一刻读到的 capacity/booked 就是当前真相,适合直接覆盖。
     *
     * <p>覆盖会不会把正在预扣的值冲大?会,但最多让个别请求多走一次库兜底,不会超卖:
     * 库的条件更新才是最终裁决。相比"每次都先 EXISTS 再 SET"的复杂度,这个代价可以接受。
     */
    public void warmUp(ScheduleEntity schedule) {
        if (schedule == null || schedule.getId() == null || schedule.getCapacity() == null) {
            return;
        }
        int booked = schedule.getBooked() == null ? 0 : schedule.getBooked();
        int remaining = Math.max(0, schedule.getCapacity() - booked);
        writeStock(schedule.getId(), remaining, schedule.getExamDate());
    }

    /** 号源被管理端改动(改容量 / 停诊 / 删除)后,删掉缓存等下次读排期重建 */
    public void evict(Long scheduleId) {
        if (scheduleId == null || !redisUsable()) {
            return;
        }
        try {
            redis.delete(stockKey(scheduleId));
            log.info("[号源] 失效预扣缓存 scheduleId={}", scheduleId);
        } catch (RuntimeException e) {
            markRedisDown("删除号源缓存 " + scheduleId, e);
        }
    }

    /**
     * 事务提交后再失效。
     * 提交前删的话,并发的读排期请求会拿旧值把 key 重新预热出来,等于白删。
     */
    public void evictAfterCommit(Long scheduleId) {
        if (scheduleId == null) {
            return;
        }
        onCommit(() -> evict(scheduleId));
    }

    /* ==================== 预扣 ==================== */

    private DeductState preDeduct(Long scheduleId, int count) {
        if (!redisUsable()) {
            return DeductState.FALLBACK;
        }
        try {
            Long r = redis.execute(DEDUCT_SCRIPT, List.of(stockKey(scheduleId)), String.valueOf(count));
            if (r == null) {
                return DeductState.FALLBACK;
            }
            if (r == -1L) {
                return DeductState.SOLD_OUT;
            }
            if (r == -2L) {
                return DeductState.FALLBACK;
            }
            return DeductState.PRE_DEDUCTED;
        } catch (RuntimeException e) {
            // Redis 挂了不能变成"预约不可用":熔断后本次及后续 30 秒直接走库
            markRedisDown("预扣号源 " + scheduleId, e);
            return DeductState.FALLBACK;
        }
    }

    /* ==================== Redis 读写 ==================== */

    private void writeStock(Long scheduleId, int remaining, LocalDate examDate) {
        if (!redisUsable()) {
            return;
        }
        try {
            redis.opsForValue().set(stockKey(scheduleId), String.valueOf(remaining), ttlOf(examDate));
        } catch (RuntimeException e) {
            markRedisDown("写入号源缓存 " + scheduleId, e);
        }
    }

    /** 回补:只在 key 还存在时加,避免凭空造出一个假余量 */
    private void giveBack(Long scheduleId, int count) {
        if (!redisUsable()) {
            // 熔断期间补不了:Redis 恢复后第一次扣减会走 -2 分支直连库,不会超卖,只是挡板暂时失效
            log.warn("[号源] Redis 不可用,跳过回补 scheduleId={} count={}", scheduleId, count);
            return;
        }
        try {
            redis.execute(GIVE_BACK_SCRIPT, List.of(stockKey(scheduleId)), String.valueOf(count));
        } catch (RuntimeException e) {
            markRedisDown("回补号源 " + scheduleId, e);
        }
    }

    /** 体检日次日 0 点过期;若已过(补录旧数据),至少留 1 小时,免得刚写就没了 */
    private static Duration ttlOf(LocalDate examDate) {
        LocalDate expireOn = (examDate == null ? LocalDate.now() : examDate).plusDays(1);
        Duration ttl = Duration.between(LocalDateTime.now(), expireOn.atStartOfDay());
        return ttl.compareTo(MIN_TTL) < 0 ? MIN_TTL : ttl;
    }

    private static String stockKey(Long scheduleId) {
        return STOCK_KEY_PREFIX + scheduleId;
    }

    /* ==================== 事务钩子 ==================== */

    /** 事务回滚后才执行;没有事务(单测直接调)就什么也不做 —— 没有回滚这回事 */
    private void onRollback(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    action.run();
                }
            }
        });
    }

    /** 事务提交后执行;没有事务就立刻执行 */
    private void onCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    /* ==================== 降级 ==================== */

    private boolean redisUsable() {
        return System.currentTimeMillis() >= redisSkipUntil;
    }

    private void markRedisDown(String scene, Exception e) {
        redisSkipUntil = System.currentTimeMillis() + REDIS_BREAKER_MS;
        log.warn("[号源] Redis 不可用({}),{}ms 内改为直连数据库(功能正常,只是少一层挡板)。cause={}",
                scene, REDIS_BREAKER_MS, e.getMessage());
    }

    /** 本次扣减走的是哪条路 */
    private enum DeductState {
        /** Redis 已经扣掉了,库失败或事务回滚都要补回 */
        PRE_DEDUCTED,
        /** Redis 没参与(未预热 / 已熔断),只靠库 */
        FALLBACK,
        /** Redis 明确没号 */
        SOLD_OUT
    }
}
