package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.vo.OrderDetailVO;
import com.kangjian.cloud.order.vo.OrderItemVO;
import com.kangjian.cloud.order.vo.OrderListVO;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 我的订单查询。所有查询都带 customer_id,防止越权看别人的订单。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderQueryService {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final StoreMapper storeMapper;
    private final CustomerMapper customerMapper;

    /**
     * 我的订单列表(可按状态中文或数字过滤)。
     * ★ 返回 RPage —— 前端拿的是 res.list(以后加分页就填真 total)
     */
    public RPage<OrderListVO> list(String statusParam) {
        Long customerId = UserContext.getUserId();

        LambdaQueryWrapper<OrderEntity> wrapper = new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getCustomerId, customerId)
                .orderByDesc(OrderEntity::getId);

        Integer status = parseStatus(statusParam);
        if (status != null) {
            wrapper.eq(OrderEntity::getStatus, status);
        }

        List<OrderEntity> orders = orderMapper.selectList(wrapper);
        if (orders.isEmpty()) {
            return RPage.of(0, Collections.emptyList());
        }

        // 批量查门店名(避免 N+1)
        Set<Long> storeIds = orders.stream().map(OrderEntity::getStoreId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> storeNameMap = storeIds.isEmpty() ? Collections.emptyMap()
                : storeMapper.selectBatchIds(storeIds).stream()
                        .collect(Collectors.toMap(StoreEntity::getId, StoreEntity::getName));

        // 批量查明细,按 orderId 分组(避免每单一次查询)
        List<Long> orderIds = orders.stream().map(OrderEntity::getId).toList();
        Map<Long, List<OrderItemVO>> itemsByOrder = orderItemMapper.selectList(
                        new LambdaQueryWrapper<OrderItemEntity>()
                                .in(OrderItemEntity::getOrderId, orderIds)
                                .orderByAsc(OrderItemEntity::getId))
                .stream()
                .collect(Collectors.groupingBy(OrderItemEntity::getOrderId,
                        Collectors.mapping(OrderQueryService::toItemVO, Collectors.toList())));

        List<OrderListVO> list = orders.stream()
                .map(o -> OrderListVO.builder()
                        .orderNo(o.getOrderNo())
                        .status(statusText(o.getStatus()))
                        .statusCode(o.getStatus())
                        .createTime(o.getCreateTime())
                        .amount(o.getPayAmount())
                        .storeId(o.getStoreId())
                        .storeName(storeNameMap.get(o.getStoreId()))
                        .packageList(itemsByOrder.getOrDefault(o.getId(), Collections.emptyList()))
                        .build())
                .toList();

        return RPage.of(list.size(), list);
    }

    /** 订单详情(★ 必须同时带 orderNo 和 customerId) */
    public OrderDetailVO detail(String orderNo) {
        Long customerId = UserContext.getUserId();

        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (order == null) {
            // 提示语统一用"不存在",不暴露"存在但不是你的"
            throw new BizException("订单不存在");
        }

        List<OrderItemVO> packageList = orderItemMapper.selectList(
                        new LambdaQueryWrapper<OrderItemEntity>()
                                .eq(OrderItemEntity::getOrderId, order.getId())
                                .orderByAsc(OrderItemEntity::getId))
                .stream().map(OrderQueryService::toItemVO).toList();

        StoreEntity store = order.getStoreId() == null ? null : storeMapper.selectById(order.getStoreId());
        CustomerEntity customer = customerMapper.selectById(customerId);

        return OrderDetailVO.builder()
                .orderNo(order.getOrderNo())
                .status(statusText(order.getStatus()))
                .statusCode(order.getStatus())
                .createTime(order.getCreateTime())
                .expireTime(order.getExpireTime())
                .customerName(customerName(customer))
                .storeName(store == null ? null : store.getName())
                .appointmentDate(null)      // v1 订单表未存时段,预约模块做完再补
                .appointmentSlot(null)
                .amount(order.getPayAmount())
                .discount(order.getDiscountAmount())
                .packageList(packageList)
                .build();
    }

    /** 明细转前端字段:package_name→name, sub_price→price */
    private static OrderItemVO toItemVO(OrderItemEntity i) {
        return OrderItemVO.builder()
                .packageId(i.getPackageId())
                .name(i.getPackageName())
                .price(i.getSubPrice())
                .quantity(i.getQuantity())
                .amount(i.getAmount())
                .build();
    }

    private static String customerName(CustomerEntity c) {
        if (c == null) return null;
        if (StringUtils.hasText(c.getRealName())) return c.getRealName();
        if (StringUtils.hasText(c.getNickname())) return c.getNickname();
        return c.getUsername();
    }

    /** 前端传的可能是中文("待支付")也可能是数字,都能处理;空则不过滤 */
    private static Integer parseStatus(String raw) {
        if (!StringUtils.hasText(raw)) return null;
        String s = raw.trim();
        switch (s) {
            case "待支付": return 0;
            case "已支付": return 1;
            case "已预约": return 2;
            case "已完成": return 3;
            case "已取消": return 4;
            case "退款中": return 5;
            default:
                try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
        }
    }

    /** 状态码 -> 中文(前端按中文判断) */
    static String statusText(Integer status) {
        if (status == null) return "未知";
        return switch (status) {
            case 0 -> "待支付";
            case 1 -> "已支付";
            case 2 -> "已预约";
            case 3 -> "已完成";
            case 4 -> "已取消";
            case 5 -> "退款中";
            default -> "未知";
        };
    }
}