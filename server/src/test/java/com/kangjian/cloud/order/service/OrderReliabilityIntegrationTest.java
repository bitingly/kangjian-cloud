package com.kangjian.cloud.order.service;

import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql:.*")
@SpringBootTest(properties = {
        "spring.datasource.url=${TEST_DB_URL}",
        "spring.datasource.username=${TEST_DB_USER:root}",
        "spring.datasource.password=${TEST_DB_PASSWORD:1234}",
        "spring.data.redis.database=${TEST_REDIS_DB:15}",
        "kj.jwt.secret=reliability-test-only-secret-0123456789abcdef"
})
class OrderReliabilityIntegrationTest {
    @Autowired private OrderMapper orders;
    @Autowired private CouponUserMapper coupons;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private TransactionTemplate transactions;

    @Test
    void expiredLeaseCanBeReclaimedAndOldAcknowledgementCannotDeleteIt() {
        String key = "kj:test:delay:" + UUID.randomUUID();
        var firstWorker = new OrderDelayQueue(redis, key);
        var secondWorker = new OrderDelayQueue(redis, key);
        try {
            firstWorker.push("order", 0);
            var original = firstWorker.claimDue(1, 1_000);
            assertThat(original).hasSize(1);
            assertThat(secondWorker.claimDue(1)).isEmpty();

            // No acknowledgement from the first worker models a process exit after claiming.
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(redis.opsForZSet().score(key, "order")).isLessThanOrEqualTo((double) System.currentTimeMillis()));
            var replacement = secondWorker.claimDue(1);
            assertThat(replacement).hasSize(1);
            assertThat(replacement.get(0).leaseDeadline()).isGreaterThan(original.get(0).leaseDeadline());
            firstWorker.acknowledge(original.get(0));
            assertThat(redis.opsForZSet().zCard(key)).isEqualTo(1);
            secondWorker.acknowledge(replacement.get(0));
            assertThat(redis.opsForZSet().zCard(key)).isZero();
        } finally {
            redis.delete(key);
        }
    }

    @Test
    void paymentAndTimeoutHaveOneWinnerAndOnlyTimeoutReturnsTheCoupon() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 18);
        String key = "kj:test:delay:" + suffix;
        var queue = new OrderDelayQueue(redis, key);
        var order = new OrderEntity();
        order.setOrderNo("KJIT" + suffix);
        long fixtureId = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        order.setCustomerId(fixtureId);
        order.setCouponId(fixtureId);
        order.setStoreId(1L);
        order.setPayAmount(new BigDecimal("25.00"));
        order.setStatus(0);
        order.setPayStatus(0);
        order.setExpireTime(LocalDateTime.now().minusMinutes(1));
        orders.insert(order);
        var meters = new SimpleMeterRegistry();
        try {
            coupons.insertUnused(fixtureId, fixtureId, 1, LocalDateTime.now().plusDays(1));
            assertThat(coupons.markUsed(fixtureId, fixtureId, order.getId())).isOne();
            queue.push(order.getOrderNo(), 0);
            var timeout = new OrderTimeoutService(orders, queue, coupons, transactions, meters);
            OrderEntity payment = new OrderEntity();
            payment.setId(order.getId());
            payment.setPayChannel("MOCK");
            payment.setTradeNo("IT" + suffix);
            payment.setPayTime(LocalDateTime.now());

            var closing = CompletableFuture.runAsync(timeout::consumeDelayQueue);
            var applying = CompletableFuture.supplyAsync(() -> orders.markPaidIfPending(payment));
            int paid = applying.get(10, TimeUnit.SECONDS);
            closing.get(10, TimeUnit.SECONDS);

            OrderEntity result = orders.selectById(order.getId());
            int couponStatus = jdbc.queryForObject(
                    "SELECT status FROM mkt_coupon_user WHERE coupon_id = ? AND customer_id = ?",
                    Integer.class, fixtureId, fixtureId);
            assertThat(result.getStatus()).isEqualTo(paid == 1 ? 1 : 4);
            assertThat(result.getPayStatus()).isEqualTo(paid);
            assertThat(couponStatus).isEqualTo(paid);
            assertThat(orders.markPaidIfPending(payment)).isZero();
            assertThat(redis.opsForZSet().zCard(key)).isZero();
        } finally {
            meters.close();
            redis.delete(key);
            jdbc.update("DELETE FROM mkt_coupon_user WHERE coupon_id = ? AND customer_id = ?", fixtureId, fixtureId);
            jdbc.update("DELETE FROM oms_order WHERE id = ?", order.getId());
        }
    }
}
