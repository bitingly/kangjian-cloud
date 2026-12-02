package com.kangjian.cloud.payment;

import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.channel.RefundResult;
import com.kangjian.cloud.order.entity.RefundEntity;
import com.kangjian.cloud.order.mapper.RefundMapper;
import com.kangjian.cloud.payment.service.RefundExecutor;
import com.kangjian.cloud.payment.service.RefundTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 退款执行器的单元测试。
 *
 * 这个类存在的理由就是"把远程调用从事务里拿出来",所以测试重点不是金额算得对不对,
 * 而是失败路径:渠道缺失、渠道抛异常、渠道拒绝,三种情况都必须把退款单置成失败并返回 fail。
 */
@ExtendWith(MockitoExtension.class)
class RefundExecutorTest {

    @Mock private Map<String, PaymentChannel> channels;
    @Mock private RefundMapper refundMapper;
    @Mock private PlatformTransactionManager transactionManager;

    @InjectMocks private RefundExecutor executor;

    /** TransactionTemplate 会真的去开事务,必须让事务管理器返回一个状态对象 */
    private void stubTransaction() {
        given(transactionManager.getTransaction(any())).willReturn(mock(TransactionStatus.class));
    }

    @Test
    @DisplayName("支付渠道未配置:退款单置为失败,返回 fail")
    void channelMissing_marksFailed() {
        stubTransaction();
        RefundTask task = task("UNKNOWN_CHANNEL");

        RefundResult result = executor.doRefund(task);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getFailReason()).contains("支付渠道未配置");
        // 退款单必须被改成失败态,否则会一直挂在"处理中"
        verify(refundMapper).updateById(any(RefundEntity.class));
    }

    @Test
    @DisplayName("渠道退款成功:返回成功结果")
    void channelSuccess_returnsOk() {
        PaymentChannel channel = mock(PaymentChannel.class);
        given(channels.get("alipay")).willReturn(channel);
        given(channel.refund(any())).willReturn(RefundResult.ok("ALI_TRADE_001"));

        RefundResult result = executor.doRefund(task("ALIPAY"));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getTradeNo()).isEqualTo("ALI_TRADE_001");
    }

    @Test
    @DisplayName("渠道抛异常(网络/密钥):不冒泡,退款单置失败")
    void channelThrows_marksFailed() {
        stubTransaction();
        PaymentChannel channel = mock(PaymentChannel.class);
        given(channels.get("alipay")).willReturn(channel);
        given(channel.refund(any())).willThrow(new RuntimeException("Connection reset"));

        RefundResult result = executor.doRefund(task("ALIPAY"));

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getFailReason()).contains("Connection reset");
        verify(refundMapper).updateById(any(RefundEntity.class));
    }

    @Test
    @DisplayName("渠道拒绝退款:返回失败并带渠道给的原因")
    void channelRejected_returnsFail() {
        stubTransaction();
        PaymentChannel channel = mock(PaymentChannel.class);
        given(channels.get("alipay")).willReturn(channel);
        given(channel.refund(any())).willReturn(RefundResult.fail("交易已全额退款"));

        RefundResult result = executor.doRefund(task("ALIPAY"));

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getFailReason()).contains("交易已全额退款");
    }

    @Test
    @DisplayName("任务为空:直接返回 fail,不碰渠道也不碰库")
    void nullTask_returnsFail() {
        RefundResult result = executor.doRefund(null);

        assertThat(result.isSuccess()).isFalse();
    }

    // ---------------------------------------------------------------- 测试数据

    private static RefundTask task(String channelCode) {
        return RefundTask.builder()
                .orderId(100L)
                .orderNo("KJ20261201120000001")
                .payId(1L)
                .payNo("P20261201120000001")
                .refundNo("R20261201120000001")
                .channelCode(channelCode)
                .amount(new BigDecimal("299.00"))
                .reason("用户取消订单")
                .refundId(500L)
                .build();
    }
}
