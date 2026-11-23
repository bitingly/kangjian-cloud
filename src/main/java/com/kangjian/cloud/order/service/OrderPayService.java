package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 模拟支付。
 * 状态机:待支付(0) -> 已支付(1)
 * 幂等:已经支付过的订单再次请求,直接返回成功(不重复改状态、不重复"扣钱")
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderPayService {

    private final OrderMapper orderMapper;

    @Transactional(rollbackFor = Exception.class)
    public void pay(String orderNo) {
        Long customerId = UserContext.getUserId();

        // ★ 归属校验:只能付自己的订单
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }

        // ★ 幂等:已支付直接成功返回
        if (Integer.valueOf(1).equals(order.getPayStatus())) {
            log.info("[支付] 重复支付请求,已幂等返回 orderNo={}", orderNo);
            return;
        }

        // 状态机校验:只有"待支付"能付
        if (!Integer.valueOf(0).equals(order.getStatus())) {
            throw new BizException("当前订单状态不允许支付");
        }

        OrderEntity update = new OrderEntity();
        update.setId(order.getId());
        update.setStatus(1);            // 已支付待约号
        update.setPayStatus(1);         // 支付成功
        update.setPayChannel("mock");
        update.setTradeNo("MOCK" + System.currentTimeMillis());
        update.setPayTime(LocalDateTime.now());
        orderMapper.updateById(update);

        log.info("[支付] 成功 orderNo={} payAmount={}", orderNo, order.getPayAmount());
    }
}