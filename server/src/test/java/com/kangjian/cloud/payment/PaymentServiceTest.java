package com.kangjian.cloud.payment;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.config.PayProperties;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.service.OrderDelayQueue;
import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.entity.PaymentEntity;
import com.kangjian.cloud.payment.mapper.PaymentMapper;
import com.kangjian.cloud.payment.reconcile.entity.ReconcileDiffEntity;
import com.kangjian.cloud.payment.reconcile.mapper.ReconcileDiffMapper;
import com.kangjian.cloud.payment.service.PaymentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 支付回调的单元测试。
 *
 * 覆盖三件最容易出事故的事:
 *   1. 支付宝重复通知同一个结果 —— 不能重复入账
 *   2. 回调金额和渠道实收金额不一致 —— 必须拒绝
 *   3. 查单显示未支付 —— 不能把订单标成已支付
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock private PaymentMapper paymentMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private OrderItemMapper orderItemMapper;
    @Mock private Map<String, PaymentChannel> channels;
    @Mock private PayProperties properties;
    @Mock private OrderDelayQueue delayQueue;
    @Mock private ReconcileDiffMapper reconcileDiffMapper;
    /** 事务边界由 TransactionTemplate 显式打开;mock 掉管理器后 executeWithoutResult 照常执行业务体 */
    @Mock private PlatformTransactionManager transactionManager;

    @InjectMocks private PaymentService service;

    @Test
    @DisplayName("重复回调:支付单已是成功状态,直接返回 true 且不重复入账")
    void duplicateNotify_ignored() {
        given(paymentMapper.selectOne(any())).willReturn(payment("P001", 1, "299.00"));

        boolean paid = service.confirmPaid("P001", "T001");

        assertThat(paid).isTrue();
        // 关键断言:没有第二次 updateById,也就没有第二次记账
        verify(paymentMapper, never()).updateById(any(PaymentEntity.class));
    }

    @Test
    void confirmedPaymentDoesNotReopenAnAlreadyClosedOrder() {
        given(paymentMapper.selectOne(any())).willReturn(payment("P005", 0, "299.00"));
        PaymentChannel channel = mock(PaymentChannel.class);
        given(channels.get("alipay")).willReturn(channel);
        given(channel.queryPaid("P005")).willReturn(true);
        given(channel.queryPaidAmount("P005")).willReturn(new BigDecimal("299.00"));
        OrderEntity closed = new OrderEntity();
        closed.setId(100L);
        closed.setStatus(4);
        closed.setPayStatus(0);
        closed.setPayAmount(new BigDecimal("299.00"));
        given(orderMapper.selectById(100L)).willReturn(closed);
        given(paymentMapper.update(any(), any())).willReturn(1);

        assertThat(service.confirmPaid("P005", "T005", null, "{}")).isTrue();

        verify(orderMapper, never()).updateById(any(OrderEntity.class));
        verify(paymentMapper).update(org.mockito.ArgumentMatchers.argThat(p ->
                Boolean.TRUE.equals(p.getReconcileRequired()) && "T005".equals(p.getTradeNo())), any());
        verify(reconcileDiffMapper).insert(org.mockito.ArgumentMatchers.argThat((ReconcileDiffEntity diff) ->
                "PAYMENT_SUCCESS_NOT_APPLIED".equals(diff.getDiffType()) && "P005".equals(diff.getPayNo())));
        verify(delayQueue, never()).remove(any());
    }

    @Test
    void previouslyRecordedUnappliedPaymentDoesNotShowSuccessToCustomer() {
        PaymentEntity payment = payment("P006", 1, "299.00");
        payment.setReconcileRequired(true);
        given(paymentMapper.selectOne(any())).willReturn(payment);

        assertThat(service.confirmPaid("P006", "T006")).isFalse();
        assertThat(service.confirmPaid("P006", "T006", null, "{}")).isTrue();
    }

    @Test
    @DisplayName("回调金额与渠道实收金额不一致:抛业务异常,拒绝入账")
    void amountMismatch_rejected() {
        given(paymentMapper.selectOne(any())).willReturn(payment("P002", 0, "299.00"));
        PaymentChannel channel = mock(PaymentChannel.class);
        given(channels.get("alipay")).willReturn(channel);
        given(channel.queryPaid("P002")).willReturn(true);
        given(channel.queryPaidAmount("P002")).willReturn(new BigDecimal("0.01"));  // 实收 1 分

        assertThatThrownBy(() -> service.confirmPaid("P002", "T002", new BigDecimal("299.00")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不一致");

        verify(paymentMapper, never()).updateById(any(PaymentEntity.class));
    }

    @Test
    @DisplayName("渠道查单未支付:返回 false,不动订单")
    void notPaidYet_returnsFalse() {
        given(paymentMapper.selectOne(any())).willReturn(payment("P003", 0, "299.00"));
        PaymentChannel channel = mock(PaymentChannel.class);
        given(channels.get("alipay")).willReturn(channel);
        given(channel.queryPaid("P003")).willReturn(false);

        assertThat(service.confirmPaid("P003", "T003")).isFalse();
        verify(paymentMapper, never()).updateById(any(PaymentEntity.class));
    }

    @Test
    @DisplayName("支付单不存在:返回 false,不抛异常(避免回调重试风暴)")
    void unknownPayNo_returnsFalse() {
        given(paymentMapper.selectOne(any())).willReturn(null);

        assertThat(service.confirmPaid("P404", "T404")).isFalse();
    }

    @Test
    @DisplayName("支付单号为空白:直接返回 false")
    void blankPayNo_returnsFalse() {
        assertThat(service.confirmPaid("  ", "T405")).isFalse();
        verify(paymentMapper, never()).selectOne(any());
    }

    // ---------------------------------------------------------------- 测试数据

    /** channel 存的是大写(和线上数据一致),service 内部会转小写去取 bean */
    private static PaymentEntity payment(String payNo, int status, String amount) {
        PaymentEntity p = new PaymentEntity();
        p.setId(1L);
        p.setPayNo(payNo);
        p.setOrderId(100L);
        p.setOrderNo("KJ20261201120000001");
        p.setChannel("ALIPAY");
        p.setAmount(new BigDecimal(amount));
        p.setStatus(status);
        return p;
    }
}
