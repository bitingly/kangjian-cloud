package com.kangjian.cloud.order;

import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.service.OrderDelayQueue;
import com.kangjian.cloud.order.service.OrderTimeoutService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class OrderTimeoutServiceIsolationTest {
    @Mock private OrderMapper orders;
    @Mock private OrderDelayQueue queue;
    @Mock private CouponUserMapper coupons;
    @Mock private PlatformTransactionManager transactionManager;
    private OrderTimeoutService service;

    @BeforeEach
    void setUp() {
        service = new OrderTimeoutService(orders, queue, coupons,
                new TransactionTemplate(transactionManager), new SimpleMeterRegistry());
    }

    @Test
    void couponFailureRollsBackWithoutAcknowledgingAndOtherOrdersStillCommit() {
        var failed = new OrderDelayQueue.Claim("FAILED", 10);
        var closed = new OrderDelayQueue.Claim("CLOSED", 10);
        var first = new SimpleTransactionStatus();
        var second = new SimpleTransactionStatus();
        given(queue.claimDue(100)).willReturn(List.of(failed, closed));
        given(transactionManager.getTransaction(any())).willReturn(first, second);
        given(orders.selectOne(any())).willReturn(unpaid(1, -1), unpaid(2, -1));
        given(orders.update(any(), any())).willReturn(1);
        doThrow(new TransientDataAccessResourceException("coupon write failed"))
                .when(coupons).releaseByOrder(1L);

        service.consumeDelayQueue();

        var order = inOrder(orders, coupons, transactionManager, queue);
        order.verify(orders).update(any(), any());
        order.verify(coupons).releaseByOrder(1L);
        order.verify(transactionManager).rollback(first);
        order.verify(orders).update(any(), any());
        order.verify(coupons).releaseByOrder(2L);
        order.verify(transactionManager).commit(second);
        order.verify(queue).acknowledge(closed);
        verify(queue, never()).acknowledge(failed);
    }

    @Test
    void casLoserDoesNotReturnCoupons() {
        var claim = new OrderDelayQueue.Claim("PAID_DURING_CLOSE", 10);
        given(queue.claimDue(100)).willReturn(List.of(claim));
        given(transactionManager.getTransaction(any())).willReturn(new SimpleTransactionStatus());
        given(orders.selectOne(any())).willReturn(unpaid(1, -1));
        given(orders.update(any(), any())).willReturn(0);

        service.consumeDelayQueue();

        verifyNoInteractions(coupons);
        verify(queue).acknowledge(claim);
    }

    @Test
    void earlyTaskRetainsLeaseAndDoesNotCloseTheOrder() {
        var claim = new OrderDelayQueue.Claim("EARLY", 10);
        given(queue.claimDue(100)).willReturn(List.of(claim));
        given(transactionManager.getTransaction(any())).willReturn(new SimpleTransactionStatus());
        given(orders.selectOne(any())).willReturn(unpaid(1, 5));

        service.consumeDelayQueue();

        verify(orders, never()).update(any(), any());
        verify(queue, never()).acknowledge(claim);
        verifyNoInteractions(coupons);
    }

    private OrderEntity unpaid(long id, int expiresInMinutes) {
        OrderEntity order = new OrderEntity();
        order.setId(id);
        order.setCouponId(id);
        order.setStatus(0);
        order.setPayStatus(0);
        order.setExpireTime(LocalDateTime.now().plusMinutes(expiresInMinutes));
        return order;
    }
}
