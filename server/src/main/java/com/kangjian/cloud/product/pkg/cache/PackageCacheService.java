package com.kangjian.cloud.product.pkg.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.config.PackageCacheProperties;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageGroupVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import com.kangjian.cloud.product.pkg.vo.PackageVo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * 套餐详情缓存(手写 read-through,<b>没有用 @Cacheable</b>)。
 *
 * <pre>
 *   key                     value                    TTL
 *   kj:pkg:detail:{id}      详情 VO 的 JSON           1800s + 随机 0~300s(防雪崩)
 *   kj:pkg:detail:{id}      __NULL__                 90s(空标记,防穿透)
 *   kj:pkg:lock:{id}        随机 UUID(持有者令牌)    5s(互斥重建锁,防击穿)
 * </pre>
 *
 * <p>三个经典问题在这里是一起处理的:
 * <ul>
 *   <li><b>穿透</b>:DB 查不到(不存在 / 已下架)时写入 {@link #NULL_MARKER},
 *       之后的同样请求在 TTL 内直接抛业务异常,一次 DB 都不打;</li>
 *   <li><b>击穿</b>:热点 key 过期瞬间用 Redisson {@code RLock} 抢锁(显式 5 秒租期、
 *       关闭看门狗),只有一个线程回源写缓存,其余线程以 20ms 自旋等它(最多 200ms),
 *       等不到就直接回源,绝不长时间阻塞;</li>
 *   <li><b>雪崩</b>:TTL = 基础值 + 每 key 随机抖动,不会有一批 key 在同一秒集体失效。</li>
 * </ul>
 *
 * <p><b>为什么回源的 SQL 也写在这个类里</b>:{@code PackageService.detail()} 要调用本类,
 * 如果本类再反过来依赖 {@code PackageService} 就构成循环依赖(constructor 注入会直接启动失败)。
 * 把 read-through 的 loader 放在缓存这一侧,依赖方向永远是 controller → service → cache → mapper。
 *
 * <p><b>为什么不用 @Cacheable</b>:注解的 TTL 只能靠 CacheManager 全局配,做不了
 * "基础 TTL + 每 key 随机抖动";也没有空值标记、互斥重建、命中率统计这些控制点。
 * 手写之后三个问题的处理过程在代码里一眼可见,日志也能直接演示。
 *
 * <p><b>Redis 只是加速器</b>:任何一步 Redis 异常都只打 warn 并降级为直查 DB,
 * 不向用户抛异常;Redis 没起时应用照常启动(见 {@link #checkRedisOnStartup()})。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PackageCacheService {

    /* ==================== key 规范 ==================== */

    /** 详情缓存前缀。kj = 康检,按业务分前缀,redis-cli 里好筛,evictAll 也好 SCAN */
    private static final String DETAIL_KEY_PREFIX = "kj:pkg:detail:";

    /** 互斥重建锁的前缀(和详情 key 分开,避免误删) */
    private static final String LOCK_KEY_PREFIX = "kj:pkg:lock:";

    /** 空标记:DB 里查不到时占位。用固定字符串而不是 null,是因为 Redis 里"没有 key"和"值是空"必须区分 */
    private static final String NULL_MARKER = "__NULL__";

    /* ==================== 时间常量(为什么是这些值) ==================== */

    /**
     * 重建锁的租期。
     *
     * <p>这里【显式】传 5 秒租期,等于关闭 Redisson 的看门狗自动续期。
     * 原因是缓存重建是毫秒级任务,不需要续期;而显式租期能保证「持锁进程被 kill」
     * 之后锁最多 5 秒自动消失,不会出现锁永远不释放、缓存永远重建不了。
     *
     * <p>反过来说:如果这是业务锁(比如「一人一单」),就该传 -1 让看门狗每 10 秒续一次,
     * 否则业务跑超过租期,锁会在业务执行中途被释放。
     */
    private static final Duration LOCK_TTL = Duration.ofSeconds(5);

    /** 自旋间隔 20ms */
    private static final long SPIN_INTERVAL_MS = 20L;

    /** 最多自旋 10 次 = 200ms。上限存在的意义:等不到就回源,保证接口响应时间不被无限拉长 */
    private static final int SPIN_MAX_TIMES = 10;

    /**
     * Redis 故障后的熔断窗口 30 秒:这段时间内不再访问 Redis。
     * 为什么需要:lettuce 连接超时是 3 秒(application.yml),Redis 挂掉时如果每个请求都先试一次,
     * 每个用户都要白等 3 秒 —— 那比"没有缓存"更糟。熔断后直接查库,Redis 恢复后自动再试。
     */
    private static final long REDIS_BREAKER_MS = 30_000L;

    /** 每 100 次访问打一条命中率日志(演示 / 排查用,不做精确统计) */
    private static final long STATS_LOG_EVERY = 100L;

    /** 与改造前 PackageService.detail 的文案保持一致,前端不用改 */
    private static final String NOT_FOUND_MSG = "套餐不存在或已下架";

    /**
     * 解锁说明:改用 Redisson 的 RLock 之后,不再需要手写「Lua 比较 value 再 DEL」。
     *
     * <p>Redisson 的 unlock 内部就是这段 Lua(比较 lockName + 线程标识再删),
     * 而且额外解决了两个手写版做不到的事:
     * ① 可重入 —— 同一线程重复加锁计数 +1,不会自己把自己锁死;
     * ② 看门狗 —— 传 leaseTime 时关掉,不传时每 1/3 租期自动续期。
     *
     * <p>保留这段注释是为了说明「手写锁不是不能用,而是有两处坑要自己补」。
     */

    /* ==================== 依赖 ==================== */

    /** StringRedisTemplate 由 spring-boot-starter-data-redis 自动配置,存 JSON 字符串(不用 JDK 序列化) */
    private final StringRedisTemplate redis;
    /** Redisson 只用来拿可重入锁;普通读写仍走 StringRedisTemplate */
    private final RedissonClient redisson;
    private final ObjectMapper objectMapper;
    private final PackageMapper packageMapper;
    private final CategoryMapper categoryMapper;
    private final PackageCacheProperties properties;

    /* ==================== 观测统计(只读 getter,给日志 / 调试看) ==================== */

    private final LongAdder hitCount = new LongAdder();
    private final LongAdder missCount = new LongAdder();
    private final LongAdder nullHitCount = new LongAdder();
    private final LongAdder accessCount = new LongAdder();

    /** Redis 熔断截止时间戳(毫秒):时间没到就完全跳过 Redis,直接查库 */
    private volatile long redisSkipUntil = 0L;

    /* ==================== 对外 API ==================== */

    /**
     * 套餐详情:缓存优先。
     *
     * <p>未命中的完整链路是「抢锁 → 双检 → 回源 → 写缓存」;
     * 没抢到锁的线程自旋等待重建完成(最多 200ms),等不到就直接回源。
     *
     * <p>Redis 只当加速器:任何 Redis 异常都降级为直查 DB,异常不会抛给用户。
     */
    public PackageVo getDetail(Long id) {
        if (id == null) {
            throw new BizException("套餐 ID 不能为空");
        }
        String key = detailKey(id);
        accessCount.increment();
        long start = System.currentTimeMillis();

        // ① 读缓存:命中正常值 / 命中空标记,都不打 DB
        CacheResult cached = readCache(key);
        if (cached.value() != null) {
            hitCount.increment();
            log.info("[缓存] 命中 {} cost={}ms", key, costMs(start));
            logStatsIfNeeded();
            return cached.value();
        }
        if (cached.nullMarker()) {
            nullHitCount.increment();       // 空值命中:防穿透的核心,一次 DB 都不打
            log.info("[缓存] 空值命中(标记 {},未打 DB) cost={}ms", key, costMs(start));
            logStatsIfNeeded();
            throw new BizException(NOT_FOUND_MSG);
        }

        // ② 未命中 → 抢重建锁,只有拿到锁的线程回源
        String lockKey = lockKey(id);
        String token = UUID.randomUUID().toString();    // 锁的持有者凭证,释放时用来确认"锁是我的"
        LockState lock = tryLock(lockKey, token);

        if (lock == LockState.ACQUIRED) {
            try {
                // 双检:抢锁的这几毫秒里,上一个持锁线程可能刚把缓存写好
                CacheResult again = readCache(key);
                if (again.value() != null) {
                    hitCount.increment();
                    log.info("[缓存] 命中(等锁期间已被重建) {} cost={}ms", key, costMs(start));
                    logStatsIfNeeded();
                    return again.value();
                }
                if (again.nullMarker()) {
                    nullHitCount.increment();
                    log.info("[缓存] 空值命中(标记 {},未打 DB) cost={}ms", key, costMs(start));
                    logStatsIfNeeded();
                    throw new BizException(NOT_FOUND_MSG);
                }
                log.info("[缓存] 抢到重建锁 {},回源 DB", lockKey);
                return loadAndCache(id, key, start);
            } finally {
                unlock(lockKey, token);     // 只删自己持有的锁(Lua 里比较 token)
            }
        }

        if (lock == LockState.UNAVAILABLE) {
            // Redis 挂了:连锁都抢不了 —— 直接查库,宁可失去击穿保护,也不能让请求失败
            return loadFromDb(id);
        }

        // ③ 没抢到锁(说明有线程正在回源):短暂自旋,等它把缓存写好
        for (int i = 1; i <= SPIN_MAX_TIMES; i++) {
            if (!redisUsable()) {
                break;                      // 等锁期间 Redis 挂了,没必要再干等
            }
            if (!sleepQuietly(SPIN_INTERVAL_MS)) {
                break;                      // 线程被中断,不再等
            }
            CacheResult waited = readCache(key);
            if (waited.value() != null) {
                hitCount.increment();
                log.info("[缓存] 等待重建后命中 {} 等待={}次 cost={}ms", key, i, costMs(start));
                logStatsIfNeeded();
                return waited.value();
            }
            if (waited.nullMarker()) {
                nullHitCount.increment();
                log.info("[缓存] 等待重建后空值命中 {} 等待={}次 cost={}ms", key, i, costMs(start));
                logStatsIfNeeded();
                throw new BizException(NOT_FOUND_MSG);
            }
        }

        // ④ 等不到(持锁线程回源太慢 / 已经挂了):直接回源,并顺手把缓存补上。
        //    这里【不返回旧值】—— 本项目的写操作是"删缓存"而不是"更新缓存",
        //    key 走到这一步本来就是过期/被删了,没有旧值可以兜底;
        //    宁可让这一个请求多打一次 DB,也不让线程继续干等(最多等 200ms)。
        log.warn("[缓存] 等待重建超时 {} 等待={}ms,降级回源", key, SPIN_MAX_TIMES * SPIN_INTERVAL_MS);
        return loadAndCache(id, key, start);
    }

    /**
     * 写操作后失效缓存(删除,不是更新)。
     *
     * <p>为什么删而不是写:并发下"先写库再写缓存"两个线程的到达顺序无法保证,
     * 很容易把旧值写回缓存(经典的缓存双写不一致);删除是幂等的,
     * 下一次读自然会回源到最新数据。
     */
    public void evictDetail(Long id) {
        if (id == null) {
            return;
        }
        String key = detailKey(id);
        if (!redisUsable()) {
            // 降级期间删不掉:库里已经是新值,但缓存里的旧值要等 TTL 到期(最多约 30 分钟)。
            // 这是"Redis 挂了也不能影响业务"换来的代价,明确写在这里。
            log.warn("[缓存] Redis 不可用,跳过失效 {} (旧值最多存活一个 TTL)", key);
            return;
        }
        try {
            Boolean deleted = redis.delete(key);
            log.info("[缓存] 失效 {} deleted={}", key, deleted);
        } catch (RuntimeException e) {
            markRedisDown("删除缓存 " + key, e);
        }
    }

    /**
     * 事务提交后再失效。create / update / delete 都在 @Transactional 里,
     * 如果在提交前就删缓存,并发的读请求会在提交前回源,把【旧值】重新写进缓存,
     * 之后 30 分钟都读到旧数据 —— 这种"删了又被旧值写回"的脏数据最难排查。
     * 没有事务(单测直接调)时立刻删,行为不变。
     */
    public void evictDetailAfterCommit(Long id) {
        afterCommit(() -> evictDetail(id));
    }

    /** 批量失效(分类改名等"一次影响很多套餐详情"的场景用),同样等事务提交后执行 */
    public void evictAllAfterCommit() {
        afterCommit(this::evictAll);
    }

    /**
     * 批量删除所有套餐详情缓存(管理端批量刷新用)。
     * 用 SCAN 而不是 KEYS:KEYS 是全库阻塞的,O(key 数量) 会卡住整个 Redis;
     * SCAN 是游标式分批遍历,单次只取一小批,对线上影响可忽略。
     */
    public void evictAll() {
        if (!redisUsable()) {
            log.warn("[缓存] Redis 不可用,跳过批量失效");
            return;
        }
        long deleted = 0;
        try {
            ScanOptions options = ScanOptions.scanOptions()
                    .match(DETAIL_KEY_PREFIX + "*")
                    .count(200)
                    .build();
            List<String> batch = new ArrayList<>(200);
            try (Cursor<String> cursor = redis.scan(options)) {
                while (cursor.hasNext()) {
                    batch.add(cursor.next());
                    if (batch.size() >= 200) {
                        deleted += deleteBatch(batch);
                        batch.clear();
                    }
                }
            }
            if (!batch.isEmpty()) {
                deleted += deleteBatch(batch);
            }
            log.info("[缓存] 批量失效完成 pattern={}* 删除={} 个 key", DETAIL_KEY_PREFIX, deleted);
        } catch (RuntimeException e) {
            markRedisDown("批量失效", e);
        }
    }

    /* ==================== 观测 ==================== */

    /** 命中次数(只读) */
    public long getHitCount() {
        return hitCount.sum();
    }

    /** 未命中次数(= 走了 DB 的次数)(只读) */
    public long getMissCount() {
        return missCount.sum();
    }

    /** 空值命中次数(防穿透挡掉的请求数,只读) */
    public long getNullHitCount() {
        return nullHitCount.sum();
    }

    /** 命中率 = 命中 / (命中 + 未命中 + 空值命中)(只读,给调试接口 / 压测脚本看) */
    public double getHitRate() {
        long hit = hitCount.sum();
        long total = hit + missCount.sum() + nullHitCount.sum();
        return total == 0 ? 0D : (double) hit / total;
    }

    /** 一行字符串形式的统计,便于直接打进日志 */
    public String stats() {
        long hit = hitCount.sum();
        long miss = missCount.sum();
        long nullHit = nullHitCount.sum();
        long total = hit + miss + nullHit;
        return String.format("hit=%d miss=%d nullHit=%d 命中率=%.1f%% access=%d",
                hit, miss, nullHit, total == 0 ? 0D : hit * 100D / total, accessCount.sum());
    }

    /* ==================== 启动自检(Redis 挂了也要能启动) ==================== */

    /**
     * 启动时 ping 一次 Redis,只是为了让"缓存是否可用"这件事在启动日志里一眼可见。
     *
     * <p>应用【不依赖】Redis 启动:spring-data-redis 是懒连接,连不上不影响启动;
     * 这里即使失败也只打 warn,并顺手触发熔断,避免第一个用户请求白等 3 秒连接超时。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void checkRedisOnStartup() {
        try {
            String pong = redis.execute((RedisCallback<String>) connection -> connection.ping());
            log.info("[缓存] Redis 连通性正常(pong={}),套餐详情缓存已启用: key={}{id}, TTL={}s+随机0~{}s, 空标记TTL={}s",
                    pong, DETAIL_KEY_PREFIX,
                    properties.detailTtlSeconds(), properties.detailJitterSeconds(),
                    properties.nullMarkerTtlSeconds());
        } catch (RuntimeException e) {
            markRedisDown("启动自检", e);
            log.warn("[缓存] Redis 不可用 → 套餐详情接口降级为直查数据库(功能正常,只是没有缓存加速)");
        }
    }

    /* ==================== 回源(真正的 DB 查询) ==================== */

    /**
     * 回源:套餐 → 分类名 → 检查组/检查项(两跳 JOIN),这是 C 端最重的读,所以才值得缓存。
     * 查不到 / 已下架统一抛业务异常,异常文案与改造前一致。
     */
    private PackageVo loadDetailFromDb(Long id) {
        PackageEntity e = packageMapper.selectById(id);
        if (e == null || e.getStatus() == null || e.getStatus() != 1) {
            throw new BizException(NOT_FOUND_MSG);
        }

        CategoryEntity category = categoryMapper.selectById(e.getCategoryId());
        PackageVo vo = PackageVo.from(e, category == null ? null : category.getName());

        List<PackageItemVo> items = packageMapper.selectItemsByPackageId(id);
        if (items == null) {
            items = List.of();
        }
        vo.setItems(items);

        // 前端详情页要"套餐 → 检查组 → 检查项"三层结构,按 groupName 分组;
        // LinkedHashMap 保证分组顺序 = SQL 里 ORDER BY g.sort 的顺序
        Map<String, List<PackageItemVo>> grouped = new LinkedHashMap<>();
        for (PackageItemVo item : items) {
            // 检查组名为空时兜底成"其他",避免前端渲染出没有标题的折叠面板
            String groupName = StringUtils.hasText(item.getGroupName()) ? item.getGroupName() : "其他";
            grouped.computeIfAbsent(groupName, name -> new ArrayList<>()).add(item);
        }
        List<PackageGroupVo> groups = new ArrayList<>(grouped.size());
        grouped.forEach((name, groupItems) -> groups.add(new PackageGroupVo(name, groupItems)));
        vo.setGroups(groups);
        vo.setGroupCount(groups.size());
        vo.setItemCount(items.size());
        return vo;
    }

    /** 所有"直接查库"的入口都走这里,统一记 miss(算命中率时要算上降级回源) */
    private PackageVo loadFromDb(Long id) {
        missCount.increment();
        return loadDetailFromDb(id);
    }

    /**
     * 回源 + 写缓存。
     * 查不到时写的是空标记(短 TTL),不是不写 —— 这是防穿透的关键。
     */
    private PackageVo loadAndCache(Long id, String key, long start) {
        PackageVo vo;
        try {
            vo = loadFromDb(id);
        } catch (BizException e) {
            // 不存在 / 已下架:写空标记,TTL 短(默认 90s),库里有数据后自然恢复
            writeCache(key, NULL_MARKER, properties.nullMarkerTtlSeconds());
            log.info("[缓存] 未命中→回源→空值(写空标记) {} cost={}ms", key, costMs(start));
            logStatsIfNeeded();
            throw e;
        }

        String json = toJson(vo);
        if (json == null) {
            // 序列化失败:数据已经在手上,照常返回,只是这次不写缓存
            log.info("[缓存] 未命中→回源 {} cost={}ms(序列化失败,本次不写缓存)", key, costMs(start));
            logStatsIfNeeded();
            return vo;
        }
        long ttl = detailTtlWithJitter();
        writeCache(key, json, ttl);
        log.info("[缓存] 未命中→回源 {} cost={}ms ttl={}s", key, costMs(start), ttl);
        logStatsIfNeeded();
        return vo;
    }

    /* ==================== 缓存读写 ==================== */

    /**
     * 详情缓存 TTL = 基础 TTL + [0, 抖动上限] 的随机秒数。
     *
     * <p>为什么要抖动(防雪崩):如果一批 key 在同一个时间点写入(比如启动预热、批量刷新),
     * 基础 TTL 又相同,它们会在同一秒集体过期,所有请求同时回源,DB 瞬间被打穿。
     * 加上随机偏移后,过期时间被摊平成一个区间,峰值就被削掉了。
     */
    private long detailTtlWithJitter() {
        long base = properties.detailTtlSeconds();
        long jitter = properties.detailJitterSeconds();
        return base + (jitter <= 0 ? 0 : ThreadLocalRandom.current().nextLong(jitter + 1));
    }

    private CacheResult readCache(String key) {
        if (!redisUsable()) {
            return CacheResult.MISS;
        }
        String value;
        try {
            value = redis.opsForValue().get(key);
        } catch (RuntimeException e) {
            markRedisDown("读缓存 " + key, e);
            return CacheResult.MISS;
        }
        if (value == null) {
            return CacheResult.MISS;
        }
        if (NULL_MARKER.equals(value)) {
            return CacheResult.NULL;
        }
        try {
            return CacheResult.hit(objectMapper.readValue(value, PackageVo.class));
        } catch (JsonProcessingException e) {
            // 脏数据(结构升级 / 手工改过):当未命中处理,并顺手删掉,免得每次都反序列化失败一遍
            log.warn("[缓存] 反序列化失败,删除脏 key {} err={}", key, e.getMessage());
            deleteQuietly(key);
            return CacheResult.MISS;
        }
    }

    /** 写缓存;Redis 出问题只打 warn 并熔断,绝不影响本次请求 */
    private void writeCache(String key, String value, long ttlSeconds) {
        if (!redisUsable()) {
            return;
        }
        try {
            redis.opsForValue().set(key, value, Duration.ofSeconds(Math.max(1L, ttlSeconds)));
        } catch (RuntimeException e) {
            markRedisDown("写缓存 " + key, e);
        }
    }

    private void deleteQuietly(String key) {
        if (!redisUsable()) {
            return;
        }
        try {
            redis.delete(key);
        } catch (RuntimeException e) {
            markRedisDown("删除缓存 " + key, e);
        }
    }

    private long deleteBatch(List<String> keys) {
        try {
            Long n = redis.delete(keys);
            return n == null ? 0L : n;
        } catch (RuntimeException e) {
            markRedisDown("批量删除缓存", e);
            return 0L;
        }
    }

    /** 对象 → JSON(用 Jackson,不用 JDK 序列化:JSON 可读、跨版本不炸、redis-cli 里能直接看) */
    private String toJson(PackageVo vo) {
        try {
            return objectMapper.writeValueAsString(vo);
        } catch (JsonProcessingException e) {
            log.warn("[缓存] 序列化失败,本次不写缓存 err={}", e.getMessage());
            return null;
        }
    }

    /* ==================== 互斥重建锁 ==================== */

    /**
     * 抢锁:Redisson RLock,带 waitTime=0(不等待,抢不到立刻返回 BUSY)。
     * 返回 ACQUIRED 才回源;BUSY 表示有别人在重建;UNAVAILABLE 表示 Redis 不可用(降级直查库)。
     */
    private LockState tryLock(String lockKey, String token) {
        if (!redisUsable()) {
            return LockState.UNAVAILABLE;
        }
        try {
            RLock lock = redisson.getLock(lockKey);
            boolean ok = lock.tryLock(0, LOCK_TTL.toSeconds(), TimeUnit.SECONDS);
            return ok ? LockState.ACQUIRED : LockState.BUSY;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LockState.BUSY;
        } catch (RuntimeException e) {
            markRedisDown("加锁 " + lockKey, e);
            return LockState.UNAVAILABLE;
        }
    }

    /**
     * 释放锁:交给 Redisson 的 unlock(内部也是「比较持有者再 DEL」的 Lua)。
     * 必须先判断 isHeldByCurrentThread —— 锁可能已经因租期到期自动释放,
     * 这时再 unlock 会抛 IllegalMonitorStateException。
     */
    private void unlock(String lockKey, String token) {
        if (!redisUsable()) {
            return;
        }
        try {
            RLock lock = redisson.getLock(lockKey);
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        } catch (RuntimeException e) {
            log.warn("[缓存] 释放锁失败(交给租期自动过期) {} err={}", lockKey, e.getMessage());
            markRedisDown("释放锁 " + lockKey, e);
        }
    }

    /* ==================== 降级 / 熔断 ==================== */

    private boolean redisUsable() {
        return System.currentTimeMillis() >= redisSkipUntil;
    }

    /**
     * Redis 故障熔断:接下来 30 秒不再访问 Redis,请求直接走数据库。
     * 这样 Redis 挂掉时用户只是"慢一点",而不是每个请求都等 3 秒连接超时;
     * 30 秒后自动重新尝试,Redis 恢复后不需要重启应用。
     */
    private void markRedisDown(String scene, Exception e) {
        redisSkipUntil = System.currentTimeMillis() + REDIS_BREAKER_MS;
        log.warn("[缓存] Redis 不可用({}),降级直查 DB;{}ms 内不再尝试 Redis。cause={}",
                scene, REDIS_BREAKER_MS, e.getMessage());
    }

    /* ==================== 小工具 ==================== */

    private static String detailKey(Long id) {
        return DETAIL_KEY_PREFIX + id;
    }

    private static String lockKey(Long id) {
        return LOCK_KEY_PREFIX + id;
    }

    private static long costMs(long startMillis) {
        return System.currentTimeMillis() - startMillis;
    }

    /** 睡一会儿;被中断时恢复中断标记并返回 false,让调用方停止等待 */
    private static boolean sleepQuietly(long millis) {
        try {
            TimeUnit.MILLISECONDS.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void logStatsIfNeeded() {
        if (accessCount.sum() % STATS_LOG_EVERY == 0) {
            log.info("[缓存] 统计 {}", stats());
        }
    }

    private void afterCommit(Runnable action) {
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

    /** 一次缓存读的结果:命中正常值 / 命中空标记 / 未命中 */
    private record CacheResult(PackageVo value, boolean nullMarker) {
        static final CacheResult MISS = new CacheResult(null, false);
        static final CacheResult NULL = new CacheResult(null, true);

        static CacheResult hit(PackageVo value) {
            return new CacheResult(value, false);
        }
    }

    /** 抢锁结果 */
    private enum LockState {
        /** 抢到了,可以回源 */
        ACQUIRED,
        /** 别人正持有锁(正在回源),自己等待 */
        BUSY,
        /** Redis 不可用,锁机制用不了 */
        UNAVAILABLE
    }
}
