package com.kangjian.cloud.order;

import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.service.OrderDelayQueue;
import com.kangjian.cloud.order.service.OrderTimeoutService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.TransientDataAccessResourceException;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 延迟队列消费的<b>异常隔离</b>与失败重入队。
 *
 * <p><b>为什么必须钉住</b>:{@code OrderDelayQueue.pollDue} 是「取出来就删」的原子操作。
 * 老实现里 {@code closeOne} 一抛异常整个 for 循环就中断,同批后面那些订单
 * <b>已经被 Lua 从队列删掉、却再也没人处理</b>,只能等 5 分钟后的扫表兜底 ——
 * 队列的「准时」承诺静默失效,而且丢得毫无痕迹。
 *
 * <p>现在每笔单独 try-catch:一笔失败不影响其他笔,失败的单独重入队(有次数上限)。
 */
@ExtendWith(MockitoExtension.class)
class OrderTimeoutServiceIsolationTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private OrderDelayQueue delayQueue;

    @InjectMocks
    private OrderTimeoutService service;

    /** 造一笔待支付订单,让 closeOne 能走到条件更新 */
    private static OrderEntity unpaidOrder(Long id, String orderNo) {
        OrderEntity o = new OrderEntity();
        o.setId(id);
        o.setOrderNo(orderNo);
        o.setStatus(0);
        o.setPayStatus(0);
        return o;
    }

    @Test
    @DisplayName("单笔关单抛异常:同批其他订单仍被处理,失败的那笔重入队")
    void consume_oneThrows_othersStillProcessed() {
        given(delayQueue.pollDue(100)).willReturn(List.of("A", "BOOM", "C"));

        // A 正常、C 正常;BOOM 查库时抛异常(模拟 DB 抖动)
        given(orderMapper.selectOne(any()))
                .willReturn(unpaidOrder(1L, "A"))
                .willThrow(new TransientDataAccessResourceException("db jitter"))
                .willReturn(unpaidOrder(3L, "C"));
        given(orderMapper.update(any(), any())).willReturn(1);

        service.consumeDelayQueue();

        // ★ 核心断言:三笔都尝试了,BOOM 的异常没有中断循环
        verify(orderMapper, times(3)).selectOne(any());
        // 失败的单独重入队
        verify(delayQueue).requeue("BOOM");
        // 成功的两笔:不该重入队,且要清掉重试计数(否则 Hash field 无限累积)
        verify(delayQueue, never()).requeue("A");
        verify(delayQueue, never()).requeue("C");
        verify(delayQueue).clearRetry("A");
        verify(delayQueue).clearRetry("C");
        // 失败的那笔不该清计数 —— 清了就等于白重试,下次又从 0 开始
        verify(delayQueue, never()).clearRetry("BOOM");
    }

    @Test
    @DisplayName("closeOne 返回 false(状态已变/订单不存在):算正常处理,清计数不重试")
    void consume_closeReturnsFalse_clearsRetryWithoutRequeue() {
        given(delayQueue.pollDue(100)).willReturn(List.of("GONE"));
        // 查不到订单 → closeOne 返回 false(队列脏数据,下单事务回滚了)
        given(orderMapper.selectOne(any())).willReturn(null);

        service.consumeDelayQueue();

        verify(orderMapper).selectOne(any());
        // 脏数据直接丢弃,不该重入队空转
        verify(delayQueue, never()).requeue(any());
        verify(delayQueue).clearRetry("GONE");
    }

    @Test
    @DisplayName("批次为空:直接返回,不碰任何下游")
    void consume_emptyBatch_noInteractions() {
        given(delayQueue.pollDue(100)).willReturn(List.of());

        service.consumeDelayQueue();

        verify(orderMapper, never()).selectOne(any());
        verify(delayQueue, never()).requeue(any());
        verify(delayQueue, never()).clearRetry(any());
    }

    @Test
    @DisplayName("全部抛异常:每笔都重入队,循环不中断")
    void consume_allThrow_eachRequeued() {
        given(delayQueue.pollDue(100)).willReturn(List.of("X", "Y", "Z"));
        given(orderMapper.selectOne(any()))
                .willThrow(new TransientDataAccessResourceException("db down"));

        service.consumeDelayQueue();

        // 三笔都试过、都被重入队 —— 没有任何一笔被静默丢弃
        verify(orderMapper, times(3)).selectOne(any());
        verify(delayQueue).requeue("X");
        verify(delayQueue).requeue("Y");
        verify(delayQueue).requeue("Z");
        verify(delayQueue, never()).clearRetry(any());
    }
}
