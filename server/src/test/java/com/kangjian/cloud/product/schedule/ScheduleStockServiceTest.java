package com.kangjian.cloud.product.schedule;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleStockServiceTest {

    private static final long SCHEDULE_ID = 20L;
    private static final String STOCK_KEY = "kj:schedule:stock:20";

    @Mock private StringRedisTemplate redis;
    @Mock private ScheduleMapper scheduleMapper;

    @Test
    void committedReleaseDuringBreakerIsBookableAfterRedisRecoversWithRetainedZero() {
        ScheduleStockService stock = new ScheduleStockService(redis, scheduleMapper);
        when(redis.delete("kj:schedule:stock:99")).thenThrow(new RedisConnectionFailureException("offline"));
        when(scheduleMapper.release(SCHEDULE_ID, 1)).thenReturn(1);
        stock.evict(99L);

        stock.release(SCHEDULE_ID, 1);
        verify(redis, never()).execute(any(RedisScript.class), eq(List.of(STOCK_KEY)), eq("1"));

        // Redis retained the old zero while unavailable. Advance the breaker without sleeping.
        ReflectionTestUtils.setField(stock, "redisSkipUntil", 0L);
        redisReportsSoldOut();
        when(scheduleMapper.book(SCHEDULE_ID, 1)).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertThatCode(() -> stock.deduct(SCHEDULE_ID, 1)).doesNotThrowAnyException();
            verify(scheduleMapper).book(SCHEDULE_ID, 1);
            verify(redis, never()).delete(STOCK_KEY);

            TransactionSynchronizationUtils.triggerAfterCommit();
            verify(redis).delete(STOCK_KEY);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void cachedSoldOutStillRejectsWhenTheDatabaseHasNoStock() {
        ScheduleStockService stock = new ScheduleStockService(redis, scheduleMapper);
        redisReportsSoldOut();

        assertThatThrownBy(() -> stock.deduct(SCHEDULE_ID, 1))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已约满");

        verify(scheduleMapper).book(SCHEDULE_ID, 1);
        verify(redis, never()).delete(STOCK_KEY);
    }

    @Test
    void bookingAgainstStaleZeroThatRollsBackLeavesCacheUntouched() {
        ScheduleStockService stock = new ScheduleStockService(redis, scheduleMapper);
        redisReportsSoldOut();
        when(scheduleMapper.book(SCHEDULE_ID, 1)).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertThatCode(() -> stock.deduct(SCHEDULE_ID, 1)).doesNotThrowAnyException();
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

            verify(redis, never()).delete(STOCK_KEY);
            verify(redis).execute(any(RedisScript.class), eq(List.of(STOCK_KEY)), eq("1"));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private void redisReportsSoldOut() {
        when(redis.execute(any(RedisScript.class), eq(List.of(STOCK_KEY)), eq("1"))).thenReturn(-1L);
    }
}
