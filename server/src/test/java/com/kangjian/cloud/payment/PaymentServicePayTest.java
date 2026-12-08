package com.kangjian.cloud.payment;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.config.PayProperties;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.service.OrderDelayQueue;
import com.kangjian.cloud.payment.channel.PayResult;
import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.entity.PaymentEntity;
import com.kangjian.cloud.payment.mapper.PaymentMapper;
import com.kangjian.cloud.payment.service.PaymentService;
import com.kangjian.cloud.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 发起支付的事务边界测试。
 *
 * 要守住的核心不变量:【channel.prepay 的远程调用,必须发生在事务之外】。
 * 原来 pay() 整个方法标了 @Transactional,支付宝一次抖动(默认超时数秒)就
 * 占着一条 Hikari 连接不放,20 条连接被吃满后全站接口排队。
 *
 * 这里用 InOrder 断言执行顺序:先 insert 支付单 → 再调渠道 → 最后才 getTransaction。
 */
@ExtendWith(MockitoExtension.class)
class PaymentServicePayTest {

    @Mock private PaymentMapper paymentMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private OrderItemMapper orderItemMapper;
    @Mock private Map<String, PaymentChannel> channels;
    @Mock private PayProperties properties;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private PaymentChannel channel;
    @Mock private OrderDelayQueue delayQueue;

    @InjectMocks private PaymentService service;

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    /* ==================== 前置校验 ==================== */

    @Test
    void alreadyPaid_returnsDoneWithoutTouchingAnything() {
        UserContext.set(7L, "customer");
        given(orderMapper.selectOne(any())).willReturn(order(1, 1, "299.00"));

        PayResult result = service.pay("KJ001");

        assertThat(result.isDone()).isTrue();
        assertThat(result.getSuccess()).isTrue();
        // 幂等返回:不落支付单、不调渠道、不开事务
        verify(paymentMapper, never()).insert(any(PaymentEntity.class));
        verifyNoInteractions(channel, transactionManager);
    }

    @Test
    void orderInWrongState_rejected() {
        UserContext.set(7L, "customer");
        given(orderMapper.selectOne(any())).willReturn(order(4, 0, "299.00"));  // 4 已取消

        assertThatThrownBy(() -> service.pay("KJ001"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不能支付");
        verify(paymentMapper, never()).insert(any(PaymentEntity.class));
    }

    @Test
    void unknownChannel_failsBeforeWritingPaymentRow() {
        UserContext.set(7L, "customer");
        given(orderMapper.selectOne(any())).willReturn(order(0, 0, "299.00"));
        given(properties.getChannel()).willReturn("mock");
        given(channels.get("mock")).willReturn(null);            // 渠道没装配

        assertThatThrownBy(() -> service.pay("KJ001"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("支付渠道未配置");
        // 渠道配错要在写库之前失败,别留下一条永远不会有下文的待支付单
        verify(paymentMapper, never()).insert(any(PaymentEntity.class));
    }

    /* ==================== 事务边界(本次重构的核心) ==================== */

    @Test
    void remoteCallHappensOutsideTransaction() {
        UserContext.set(7L, "customer");
        given(orderMapper.selectOne(any())).willReturn(order(0, 0, "299.00"));
        stubChannel();
        // 支付宝形态:返回一段表单,渠道不给结论 → 本轮不该开任何事务
        given(channel.prepay(any())).willReturn(PayResult.form("<form></form>"));

        PayResult result = service.pay("KJ001");

        assertThat(result.isForm()).isTrue();
        InOrder inOrder = inOrder(paymentMapper, channel, transactionManager);
        inOrder.verify(paymentMapper).insert(any(PaymentEntity.class));  // 先落库(payNo 必须先存在)
        inOrder.verify(channel).prepay(any());                           // 再调渠道
        inOrder.verifyNoMoreInteractions();                              // 事务根本没开
    }

    @Test
    void channelDoneSuccess_ledgerWriteRunsInTransactionAfterRemoteCall() {
        UserContext.set(7L, "customer");
        given(orderMapper.selectOne(any())).willReturn(order(0, 0, "299.00"));
        stubChannel();
        given(channel.prepay(any())).willReturn(PayResult.done(true));
        given(paymentMapper.selectOne(any())).willReturn(payment(0, "299.00"));
        given(orderMapper.selectById(any())).willReturn(order(0, 0, "299.00"));
        given(orderMapper.markPaidIfPending(any())).willReturn(1);
        given(paymentMapper.update(any(), any())).willReturn(1);

        PayResult result = service.pay("KJ001");

        assertThat(result.isDone()).isTrue();
        assertThat(result.getSuccess()).isTrue();

        // 关键顺序:渠道调用 → 才 getTransaction → commit。反过来就是把网络耗时关进了事务
        InOrder inOrder = inOrder(channel, transactionManager);
        inOrder.verify(channel).prepay(any());
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(transactionManager).commit(any());

        // 入账两张表都要动,且订单落到 1 已支付待约号 / payStatus 1
        verify(paymentMapper).update(argThat(p -> Boolean.FALSE.equals(p.getReconcileRequired())), any());
        verify(orderMapper).markPaidIfPending(argThat(o -> o.getPayTime() != null));
    }

    @Test
    void channelDoneFailure_throwsWithoutLedgerWrite() {
        UserContext.set(7L, "customer");
        given(orderMapper.selectOne(any())).willReturn(order(0, 0, "299.00"));
        stubChannel();
        given(channel.prepay(any())).willReturn(PayResult.done(false));

        assertThatThrownBy(() -> service.pay("KJ001"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("支付失败");

        // 用具体类型的实例做「从未调用」探针:BaseMapper.updateById 有 T / Collection<T> 两个重载,
        // 传 any(Class) 会因泛型推断产生歧义
        verify(paymentMapper, never()).updateById(new PaymentEntity());
        verify(orderMapper, never()).updateById(new OrderEntity());
        verifyNoInteractions(transactionManager);   // 没成功就不开事务
    }

    /* ==================== 防回退:不许把 @Transactional 加回来 ==================== */

    @Test
    void payAndConfirmMustNotDeclareTransactional() throws Exception {
        // 单测里没有 Spring 代理,加回 @Transactional 在测试中"看不出效果",
        // 所以直接用反射盯住注解本身。pay/confirmPaid 内部都含同步 HTTP 调用,
        // 一旦被声明式事务包住,Hikari 连接就会被网络耗时拖死。
        assertThat(PaymentService.class.getMethod("pay", String.class)
                .isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(PaymentService.class.getMethod("confirmPaid", String.class, String.class)
                .isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(PaymentService.class.getMethod("confirmPaid", String.class, String.class, BigDecimal.class)
                .isAnnotationPresent(Transactional.class)).isFalse();
    }

    /* ==================== 测试数据 ==================== */

    /** 渠道按配置正常装配(mock 渠道) */
    private void stubChannel() {
        PayProperties.Alipay alipay = new PayProperties.Alipay();
        given(properties.getAlipay()).willReturn(alipay);
        given(properties.getChannel()).willReturn("mock");
        given(channels.get("mock")).willReturn(channel);
    }

    private static OrderEntity order(int status, int payStatus, String amount) {
        OrderEntity o = new OrderEntity();
        o.setId(100L);
        o.setOrderNo("KJ20261201120000001");
        o.setCustomerId(7L);
        o.setStatus(status);
        o.setPayStatus(payStatus);
        o.setPayAmount(new BigDecimal(amount));
        return o;
    }

    private static PaymentEntity payment(int status, String amount) {
        PaymentEntity p = new PaymentEntity();
        p.setId(1L);
        p.setPayNo("P20261206220000001");
        p.setOrderId(100L);
        p.setOrderNo("KJ20261201120000001");
        p.setChannel("MOCK");
        p.setAmount(new BigDecimal(amount));
        p.setStatus(status);
        return p;
    }
}
