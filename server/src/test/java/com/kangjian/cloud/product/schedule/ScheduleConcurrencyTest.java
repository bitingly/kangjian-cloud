package com.kangjian.cloud.product.schedule;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 并发正确性的集成测试 —— 跑在真实 MySQL 上。
 *
 * <p>前面那些 *Test 都是纯 Mockito,证明的是"逻辑分支对不对";
 * 这里要证明的是另一件事:<b>条件更新在真并发下真的不会超卖</b>。
 * 这两件事只能靠数据库的行锁来回答, mock 里断言多少次都只是自说自话。
 *
 * <p>覆盖三个最容易出错的地方:
 * <ol>
 *   <li>号源扣减:200 个线程抢 100 个号 → 成功数必须恰好 100,booked 落在 100 而不是 137;</li>
 *   <li>还号:release 并发执行不能把 booked 减成负数;</li>
 *   <li>订单 CAS:同一张订单被 50 个请求抢"待支付→已支付" → 只能有 1 个赢。</li>
 * </ol>
 *
 * <p>运行方式:
 * <pre>
 *   本机有 MySQL(默认 localhost:3306 / root)+ Redis → mvn test 直接跑
 *   换了地址 → TEST_DB_URL / TEST_DB_USER / TEST_DB_PASSWORD 覆盖
 *   什么都没有(CI 上用 docker 服务容器,或本地纯单测)→ 本类自动 skip,不会让构建变红
 * </pre>
 * 每次运行前 Flyway 会在测试库上跑一遍全部迁移,用完只删本类造的数据,不碰演示数据。
 */
@Slf4j
@SpringBootTest(properties = {
        // 测试库与开发库分开:本类会并发写 pms_schedule / oms_order
        "spring.datasource.url=${TEST_DB_URL:jdbc:mysql://localhost:3306/kangjian_cloud_test"
                + "?useUnicode=true&characterEncoding=UTF-8&useSSL=false"
                + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&createDatabaseIfNotExist=true}",
        "spring.datasource.username=${TEST_DB_USER:root}",
        "spring.datasource.password=${TEST_DB_PASSWORD:1234}",
        // 延迟队列的 Lua 取任务不影响本类,但要保证 Redis 连不上时不影响上下文启动
        "spring.data.redis.database=${TEST_REDIS_DB:15}",
        "kj.jwt.secret=concurrency-test-only-secret-0123456789abcdef",
        // 关掉管理端空库初始化,不让测试库多出一个管理员(它不影响本类,但少点噪音)
        "logging.level.com.kangjian.cloud=warn"
})
@EnabledIf("databaseReachable")
class ScheduleConcurrencyTest {

    /** 并发线程数 = 模拟的同时点「确认预约」的人数 */
    private static final int THREADS = 200;
    /** 号源总量 */
    private static final int CAPACITY = 100;

    @Autowired
    private ScheduleMapper scheduleMapper;

    @Autowired
    private OrderMapper orderMapper;

    /** 被测对象:Redis 预扣 + MySQL 条件更新双层防线 */
    @Autowired
    private ScheduleStockService scheduleStockService;

    /** 直接读 Redis 里的余量,验证预扣层和库最终一致 */
    @Autowired
    private StringRedisTemplate redis;

    /** 本类造出来的号源 id,用完删掉 */
    private final List<Long> createdScheduleIds = new ArrayList<>();
    /** 本类造出来的订单号,用完删掉 */
    private final List<String> createdOrderNos = new ArrayList<>();

    /**
     * 没有可用的 MySQL 时跳过整个类。
     * 判断方式:直接拿与 Spring 完全相同的一组连接参数连一次,3 秒连不上就当没有。
     */
    static boolean databaseReachable() {
        String url = System.getenv().getOrDefault("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/kangjian_cloud_test"
                        + "?useUnicode=true&characterEncoding=UTF-8&useSSL=false"
                        + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&createDatabaseIfNotExist=true");
        String user = System.getenv().getOrDefault("TEST_DB_USER", "root");
        String password = System.getenv().getOrDefault("TEST_DB_PASSWORD", "1234");
        try (Connection ignored = DriverManager.getConnection(url, user, password)) {
            return true;
        } catch (Exception e) {
            log.warn("[并发测试] 连不上测试库,跳过:{}", e.getMessage());
            return false;
        }
    }

    @BeforeEach
    void setUp() {
        createdScheduleIds.clear();
        createdOrderNos.clear();
    }

    @AfterEach
    void tearDown() {
        // 只清本类造的数据,演示数据一条不碰
        if (!createdScheduleIds.isEmpty()) {
            for (Long id : createdScheduleIds) {
                redis.delete("kj:schedule:stock:" + id);
            }
            scheduleMapper.deleteBatchIds(createdScheduleIds);
        }
        if (!createdOrderNos.isEmpty()) {
            orderMapper.delete(new QueryWrapper<OrderEntity>().in("order_no", createdOrderNos));
        }
        createdScheduleIds.clear();
        createdOrderNos.clear();
    }

    @Test
    @DisplayName("200 并发抢 100 个号:成功恰好 100,booked 不越过 capacity")
    void bookNeverOversellsUnderConcurrency() throws Exception {
        Long scheduleId = newSchedule(CAPACITY);

        // 200 个线程一起冲:barrier 保证它们真的同时开始,而不是排队进方法体
        List<Integer> results = runConcurrently(THREADS,
                () -> scheduleMapper.book(scheduleId, 1));

        long success = results.stream().filter(r -> r == 1).count();
        long fail = results.stream().filter(r -> r == 0).count();
        ScheduleEntity after = scheduleMapper.selectById(scheduleId);

        log.info("[并发-扣号] 线程={} 容量={} 成功={} 失败={} booked={}",
                THREADS, CAPACITY, success, fail, after.getBooked());
        // 打到标准输出:CI 日志里可以直接 grep 这一行当实测证据
        System.out.printf("[EVIDENCE] 号源扣减 线程=%d 容量=%d 成功=%d 失败=%d 落库booked=%d%n",
                THREADS, CAPACITY, success, fail, after.getBooked());

        assertThat(success)
                .as("成功扣号数必须恰好等于容量,多一个就是超卖")
                .isEqualTo(CAPACITY);
        assertThat(fail).as("其余线程必须拿到 0 行(视为号源不足)").isEqualTo(THREADS - CAPACITY);
        assertThat(after.getBooked())
                .as("落库的 booked 必须等于容量,既不能超卖也不能少卖")
                .isEqualTo(CAPACITY);
        assertThat(after.getBooked())
                .as("booked 永远不能超过 capacity")
                .isLessThanOrEqualTo(after.getCapacity());
    }

    @Test
    @DisplayName("Redis 预扣 + 库兜底:200 并发抢 100 个号,成功恰好 100")
    void redisPreDeductNeverOversells() throws Exception {
        Long scheduleId = newSchedule(CAPACITY);
        // 模拟"用户刚打开选时段页":读排期时预热,把真实余量写进 Redis
        scheduleStockService.warmUp(scheduleMapper.selectById(scheduleId));

        List<Integer> results = runConcurrently(THREADS, () -> {
            try {
                scheduleStockService.deduct(scheduleId, 1);
                return 1;
            } catch (BizException e) {
                return 0;                 // 预扣或库拒绝,都算"没抢到"
            }
        });

        long success = results.stream().filter(r -> r == 1).count();
        long fail = results.stream().filter(r -> r == 0).count();
        ScheduleEntity after = scheduleMapper.selectById(scheduleId);
        String left = redis.opsForValue().get("kj:schedule:stock:" + scheduleId);

        log.info("[并发-Redis预扣] 线程={} 容量={} 成功={} 失败={} booked={} redis={}",
                THREADS, CAPACITY, success, fail, after.getBooked(), left);
        System.out.printf("[EVIDENCE] Redis预扣 线程=%d 容量=%d 成功=%d 失败=%d 落库booked=%d redis余量=%s%n",
                THREADS, CAPACITY, success, fail, after.getBooked(), left);

        assertThat(success)
                .as("Redis 预扣 + 库兜底,成功数必须恰好等于容量")
                .isEqualTo(CAPACITY);
        assertThat(fail).isEqualTo(THREADS - CAPACITY);
        assertThat(after.getBooked())
                .as("最终裁决在库:booked 必须等于容量,不能超卖也不能少卖")
                .isEqualTo(CAPACITY);
        assertThat(left)
                .as("Redis 扣到 0,或在库扣成功推翻预扣结果后失效")
                .isIn("0", null);
    }

    @Test
    @DisplayName("Redis 保留旧的 0 时仍能约到已归还的号,且成功后失效缓存")
    void retainedZeroDoesNotHideReleasedStock() {
        Long scheduleId = newSchedule(1);
        String key = "kj:schedule:stock:" + scheduleId;
        assertThat(scheduleMapper.book(scheduleId, 1)).isEqualTo(1);
        scheduleStockService.warmUp(scheduleMapper.selectById(scheduleId));

        // 模拟库里已经归还,但 Redis 回补被熔断跳过。
        assertThat(scheduleMapper.release(scheduleId, 1)).isEqualTo(1);
        assertThat(redis.opsForValue().get(key)).isEqualTo("0");

        scheduleStockService.deduct(scheduleId, 1);

        assertThat(scheduleMapper.selectById(scheduleId).getBooked()).isEqualTo(1);
        assertThat(redis.opsForValue().get(key)).isNull();
    }

    @Test
    @DisplayName("并发还号:booked 不会被减成负数")
    void releaseNeverGoesNegative() throws Exception {
        Long scheduleId = newSchedule(10);
        // 先正常占满 10 个号
        for (int i = 0; i < 10; i++) {
            assertThat(scheduleMapper.book(scheduleId, 1)).isEqualTo(1);
        }

        // 40 个线程各还一个号,只有 10 次能成功
        List<Integer> results = runConcurrently(40,
                () -> scheduleMapper.release(scheduleId, 1));
        long released = results.stream().filter(r -> r == 1).count();
        ScheduleEntity after = scheduleMapper.selectById(scheduleId);

        log.info("[并发-还号] 尝试 40 次 成功={} booked={}", released, after.getBooked());
        System.out.printf("[EVIDENCE] 并发还号 尝试=%d 成功=%d 落库booked=%d%n",
                40, released, after.getBooked());

        assertThat(released).as("只有 10 个号可还,多出来的必须更新 0 行").isEqualTo(10);
        assertThat(after.getBooked()).as("booked 不能被减成负数").isZero();
    }

    @Test
    @DisplayName("订单状态 CAS:50 个请求抢同一次 待支付→已支付,只有 1 个成功")
    void orderStatusCasHasSingleWinner() throws Exception {
        String orderNo = newOrder();

        // 与 AppointmentCreateService 第 ④ 步完全相同的写法
        List<Integer> results = runConcurrently(50, () -> {
            OrderEntity claim = new OrderEntity();
            claim.setStatus(2);
            return orderMapper.update(claim, new LambdaUpdateWrapper<OrderEntity>()
                    .eq(OrderEntity::getId, idOf(orderNo))
                    .eq(OrderEntity::getStatus, 1));
        });
        long winners = results.stream().filter(r -> r == 1).count();

        log.info("[并发-CAS] 50 个请求 赢家={}", winners);
        System.out.printf("[EVIDENCE] 订单状态CAS 并发请求=%d 抢到状态1->2的=%d%n", 50, winners);

        assertThat(winners)
                .as("同一张订单只能被一个请求从状态 1 抢到 2,否则会重复占号")
                .isEqualTo(1);
        assertThat(orderMapper.selectOne(new QueryWrapper<OrderEntity>()
                .eq("order_no", orderNo)).getStatus()).isEqualTo(2);
    }

    // ==================== 辅助方法 ====================

    /**
     * 让 n 个线程尽量同时执行 action,返回每个线程的返回值。
     *
     * <p>两个同步点缺一不可:
     * <ul>
     *   <li>CyclicBarrier —— 让线程真正在同一毫秒进入临界区,否则它们会排队执行,
     *       测出来的是串行结果,永远看不出超卖;</li>
     *   <li>startLatch —— 主线程等全部跑完。</li>
     * </ul>
     */
    private List<Integer> runConcurrently(int n, ConcurrentAction action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CyclicBarrier barrier = new CyclicBarrier(n);
        CountDownLatch done = new CountDownLatch(n);
        // 必须用同步集合:多个线程同时 add,普通 ArrayList 会丢元素(测试自己就出错)
        List<Integer> results = Collections.synchronizedList(new ArrayList<>(n));
        AtomicInteger crashed = new AtomicInteger();

        try {
            for (int i = 0; i < n; i++) {
                pool.submit(() -> {
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        results.add(action.run());
                    } catch (Exception e) {
                        crashed.incrementAndGet();
                        log.warn("[并发] 线程异常", e);
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertThat(done.await(60, TimeUnit.SECONDS))
                    .as("所有线程应在 60 秒内完成").isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(crashed.get()).as("并发过程中不应该有线程抛异常").isZero();
        assertThat(results).hasSize(n);
        return results;
    }

    @FunctionalInterface
    private interface ConcurrentAction {
        int run() throws Exception;
    }

    /** 造一条可预约号源,容量自定 */
    private Long newSchedule(int capacity) {
        ScheduleEntity s = new ScheduleEntity();
        s.setStoreId(990_001L);
        s.setPackageId(990_001L);
        s.setExamDate(LocalDate.now().plusDays(30));
        s.setTimeSlot("08:00-08:30");
        s.setCapacity(capacity);
        s.setBooked(0);
        s.setStatus(1);
        s.setCreateTime(LocalDateTime.now());
        s.setUpdateTime(LocalDateTime.now());
        scheduleMapper.insert(s);
        createdScheduleIds.add(s.getId());
        return s.getId();
    }

    /** 造一条状态 1(已支付待约号)的订单,给 CAS 用例抢 */
    private String newOrder() {
        String orderNo = "KJT" + System.nanoTime() % 100_000_000L;
        OrderEntity o = new OrderEntity();
        o.setOrderNo(orderNo);
        o.setCustomerId(990_001L);
        o.setStoreId(990_001L);
        o.setTotalAmount(new BigDecimal("100.00"));
        o.setDiscountAmount(BigDecimal.ZERO);
        o.setPayAmount(new BigDecimal("100.00"));
        o.setStatus(1);
        o.setPayStatus(1);
        o.setExpireTime(LocalDateTime.now().plusMinutes(30));
        o.setIdempotentKey("it-" + orderNo);
        orderMapper.insert(o);
        createdOrderNos.add(orderNo);
        return orderNo;
    }

    private Long idOf(String orderNo) {
        return orderMapper.selectOne(new QueryWrapper<OrderEntity>()
                .eq("order_no", orderNo)).getId();
    }
}
