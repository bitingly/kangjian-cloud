package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.cart.entity.CartEntity;
import com.kangjian.cloud.cart.mapper.CartQueryMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.dto.OrderCreateDTO;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.vo.OrderVO;
import com.kangjian.cloud.product.coupon.entity.CouponEntity;
import com.kangjian.cloud.product.coupon.mapper.CouponMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 提交订单。
 *
 * 设计要点:
 *  1) 商品来自【购物车勾选项】,金额由后端按套餐实时价计算 —— 前端传的商品/金额一律不信;
 *  2) 订单明细存【快照】(套餐名 + 单价),套餐日后改名调价不影响历史订单;
 *  3) 订单、明细、扣号源、清购物车 四步在同一个事务里 —— 要么全成,要么全不成;
 *  4) 幂等键 + 唯一索引 uk_order_idem:重复提交只会产生一笔订单。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCreateService {

    /** 支付超时时间(分钟) */
    private static final int PAY_TIMEOUT_MINUTES = 30;
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final CartQueryMapper cartQueryMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final CouponMapper couponMapper;
    private final ScheduleMapper scheduleMapper;

    @Transactional(rollbackFor = Exception.class)
    public OrderVO createOrder(OrderCreateDTO dto) {
        Long customerId = UserContext.getUserId();
        String idemKey = dto.getIdempotentKey() == null ? "" : dto.getIdempotentKey().trim();
        if (idemKey.isEmpty()) {
            throw new BizException("请求无效,请刷新页面后重试");
        }

        // ① 幂等快查:已经下过单就直接返回那笔订单
        OrderEntity exist = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getIdempotentKey, idemKey)
                .last("limit 1"));
        if (exist != null) {
            log.info("[订单] 幂等命中 customer={} key={} orderNo={}", customerId, idemKey, exist.getOrderNo());
            return toVo(exist);
        }

        // ② 购物车勾选项
        List<CartEntity> carts = cartQueryMapper.selectList(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getCustomerId, customerId)
                .eq(CartEntity::getChecked, 1));
        if (carts.isEmpty()) {
            throw new BizException("购物车没有选中项");
        }

        // ③ 门店校验
        StoreEntity store = storeMapper.selectById(dto.getStoreId());
        if (store == null || !Integer.valueOf(1).equals(store.getStatus())) {
            throw new BizException("门店不存在或暂停营业");
        }

        // ④ 套餐 + 金额 + 组装明细(快照)
        List<Long> packageIds = carts.stream().map(CartEntity::getPackageId).distinct().toList();
        Map<Long, PackageEntity> packageMap = packageMapper.selectBatchIds(packageIds).stream()
                .collect(Collectors.toMap(PackageEntity::getId, Function.identity()));

        BigDecimal total = BigDecimal.ZERO;
        List<OrderItemEntity> items = new ArrayList<>(carts.size());
        for (CartEntity c : carts) {
            PackageEntity p = packageMap.get(c.getPackageId());
            if (p == null || !Integer.valueOf(1).equals(p.getStatus())) {
                throw new BizException("有套餐已下架,请从购物车移除后重试");
            }
            BigDecimal subPrice = p.getPrice();
            BigDecimal amount = subPrice.multiply(BigDecimal.valueOf(c.getQuantity()));
            total = total.add(amount);

            OrderItemEntity item = new OrderItemEntity();
            item.setPackageId(p.getId());
            item.setPackageName(p.getName());     // ★ 快照:套餐名
            item.setStoreId(dto.getStoreId());
            item.setSubPrice(subPrice);           // ★ 快照:单价
            item.setQuantity(c.getQuantity());
            item.setAmount(amount);
            items.add(item);
        }

        // ⑤ 优惠券
        BigDecimal discount = calcDiscount(dto.getCouponId(), total);
        BigDecimal payAmount = total.subtract(discount).max(BigDecimal.ZERO);

        // ⑥ 插订单
        OrderEntity order = new OrderEntity();
        order.setOrderNo(nextOrderNo());
        order.setCustomerId(customerId);
        order.setStoreId(dto.getStoreId());
        order.setTotalAmount(total);
        order.setDiscountAmount(discount);
        order.setPayAmount(payAmount);
        order.setCouponId((dto.getCouponId() != null && dto.getCouponId() > 0) ? dto.getCouponId() : null);
        order.setStatus(0);          // 0 待支付
        order.setPayStatus(0);       // 0 待支付
        order.setExpireTime(LocalDateTime.now().plusMinutes(PAY_TIMEOUT_MINUTES));
        order.setIdempotentKey(idemKey);
        order.setRemark(dto.getRemark());
        orderMapper.insert(order);
        // ★ insert 之后 order.getId() 才有值(自增主键回填)

        // ⑦ 插明细(此时才能设 orderId)
        for (OrderItemEntity item : items) {
            item.setOrderId(order.getId());
            orderItemMapper.insert(item);
        }

        // ⑧ 扣号源(条件更新:余量不够则 0 行 -> 抛异常 -> 整单回滚)
        if (dto.getSlotId() != null) {
            int rows = scheduleMapper.book(dto.getSlotId(), 1);
            if (rows == 0) {
                throw new BizException("该时段已约满,请换一个时段");
            }
        }

        // ⑨ 清购物车勾选项(事务内:订单失败则购物车保留,用户可重试)
        cartQueryMapper.delete(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getCustomerId, customerId)
                .eq(CartEntity::getChecked, 1));

        log.info("[订单] 创建成功 customer={} orderNo={} total={} discount={} pay={} items={}",
                customerId, order.getOrderNo(), total, discount, payAmount, items.size());
        return toVo(order);
    }

    /** 优惠券抵扣金额(不可用直接抛业务异常) */
    private BigDecimal calcDiscount(Long couponId, BigDecimal total) {
        if (couponId == null || couponId <= 0) {
            return BigDecimal.ZERO;
        }
        CouponEntity coupon = couponMapper.selectById(couponId);
        if (coupon == null || !Integer.valueOf(1).equals(coupon.getStatus())) {
            throw new BizException("优惠券不存在或已停用");
        }
        if (!Integer.valueOf(1).equals(coupon.getType())) {
            throw new BizException("暂只支持满减券");
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(coupon.getStartTime()) || now.isAfter(coupon.getEndTime())) {
            throw new BizException("优惠券不在有效期内");
        }
        if (total.compareTo(coupon.getThreshold()) < 0) {
            throw new BizException("订单金额未达到优惠券使用门槛");
        }
        return coupon.getAmount();
    }

    /** 订单号:KJ + 年月日时分秒 + 3 位随机 */
    private String nextOrderNo() {
        return "KJ" + LocalDateTime.now().format(NO_FMT)
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

    /**
     * Entity -> Vo。
     * 只暴露前端要用的字段:订单号(跳支付页)、三个金额、状态、超时时间、创建时间。
     */
    private static OrderVO toVo(OrderEntity o) {
        if (o == null) {
            return null;
        }
        return OrderVO.builder()
                .orderNo(o.getOrderNo())
                .totalAmount(o.getTotalAmount())
                .discountAmount(o.getDiscountAmount())
                .payAmount(o.getPayAmount())
                .status(o.getStatus())
                .expireTime(o.getExpireTime())
                .createTime(o.getCreateTime())
                .build();
    }
}