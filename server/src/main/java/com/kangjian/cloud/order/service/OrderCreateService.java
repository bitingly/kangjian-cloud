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
import com.kangjian.cloud.order.mapper.CouponUserMapper;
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
 *  4) 幂等键 + 唯一索引 uk_order_customer_idem(customer_id, idempotent_key):
 *     同一用户重复提交只会产生一笔订单,不同用户用同一个 key 互不影响(P1-1)。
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
    /** 用户券实例(核销用,P1-2) */
    private final CouponUserMapper couponUserMapper;
    private final ScheduleMapper scheduleMapper;

    @Transactional(rollbackFor = Exception.class)
    public OrderVO createOrder(OrderCreateDTO dto) {
        Long customerId = UserContext.getUserId();
        String idemKey = dto.getIdempotentKey() == null ? "" : dto.getIdempotentKey().trim();
        if (idemKey.isEmpty()) {
            throw new BizException("请求无效,请刷新页面后重试");
        }

        // ① 幂等快查:已经下过单就直接返回那笔订单
        // ★ 必须带 customer_id(P1-1):幂等键是前端生成的、接口是开放的,
        //   不带 customer_id 的话用户 B 传一个和用户 A 相同的 key 就能拿到 A 的订单号/金额/状态。
        //   索引也同步改成 (customer_id, idempotent_key) —— 见 V14__order_idem_customer_scoped.sql
        OrderEntity exist = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getCustomerId, customerId)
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

        // ⑥.5 ★ 核销优惠券(P1-2)
        //   放在插订单之后:核销要把 order_id 写进 mkt_coupon_user,能反查是哪笔订单用的券。
        //   核销失败 → 抛业务异常 → 整个事务回滚(订单、明细、清购物车全部撤销),
        //   不会出现"券扣了但订单没成"或"券没扣但订单成了"。
        if (order.getCouponId() != null) {
            consumeCoupon(order.getCouponId(), customerId, order.getId());
        }

        // ⑦ 插明细(此时才能设 orderId)
        for (OrderItemEntity item : items) {
            item.setOrderId(order.getId());
            orderItemMapper.insert(item);
        }

                // ⑧ ★ 下单不扣号源
        //   理由:用户还没付款,占了号会让别人约不到,而超时关单还要把号还回去(容易漏)。
        //   号源在【约号】时才扣(AppointmentCreateService),那里有"扣减失败就回滚整单"的完整校验。
        // ⑨ 清购物车勾选项(事务内:订单失败则购物车保留,用户可重试)
        cartQueryMapper.delete(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getCustomerId, customerId)
                .eq(CartEntity::getChecked, 1));

        log.info("[订单] 创建成功 customer={} orderNo={} total={} discount={} pay={} items={}",
                customerId, order.getOrderNo(), total, discount, payAmount, items.size());
        return toVo(order);
    }

    /** 优惠券抵扣金额(不可用直接抛业务异常)。★ 只做校验,真正核销在 consumeCoupon(P1-2) */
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

    /**
     * 核销优惠券(P1-2)。
     *
     * 老问题:calcDiscount 只校验了"券存在 / 启用 / 满减类型 / 在有效期内 / 够门槛",
     *         完全没校验【这张券是不是这个用户的】、【这张券用过没有】,
     *         而全项目也没有任何一行代码把券标记成已核销 →
     *         一张"满 299 减 50"可以下单 100 次,每次都减 50。
     *
     * 现在按 mkt_coupon_user(用户券实例,DDL 里早就建好、以前零引用)核销:
     *   ① 【原子条件更新】核销:UPDATE ... SET status=1 WHERE coupon_id=? AND customer_id=? AND status=0
     *      影响行数 > 0 = 拿到券了;并发下只有一个请求能把同一张券从 0 改成 1。
     *   ② 影响行数 = 0 → 这个用户要么没领过这张券、要么已经用掉了。
     *      本项目没有领券接口(结算页对所有人展示同一批券),所以这里按【首次使用即领取】补一张,
     *      领取受两个约束:per_limit(每人限领,默认 1) 和 mkt_coupon 的发行量(received < total)。
     *   ③ 补发之后再核销一次,仍然是 0 行 → 抛业务异常,整个下单事务回滚。
     *
     * ★ 第②步的 INSERT 撞 uk_coupon_customer_seq(同一用户并发用同一张券)时不做重试:
     *   让 DuplicateKeyException 冒到 GlobalExceptionHandler 变成"操作太快了,请稍后重试",
     *   订单和券一起回滚 —— 宁可让用户重试,也不能让一张券被用两次。
     */
    private void consumeCoupon(Long couponId, Long customerId, Long orderId) {
        if (couponUserMapper.markUsed(couponId, customerId, orderId) > 0) {
            log.info("[订单] 优惠券核销成功 coupon={} customer={} order={}", couponId, customerId, orderId);
            return;
        }

        CouponEntity coupon = couponMapper.selectById(couponId);
        if (coupon == null) {
            throw new BizException("优惠券不存在");
        }
        int perLimit = (coupon.getPerLimit() == null || coupon.getPerLimit() <= 0) ? 1 : coupon.getPerLimit();
        int owned = couponUserMapper.countOwned(couponId, customerId);
        if (owned >= perLimit) {
            throw new BizException("该优惠券已使用,不能重复使用");
        }

        // 发行量:received + 1,且 received < total 才生效(原子)
        if (couponUserMapper.claimFromTemplate(couponId) == 0) {
            throw new BizException("优惠券已领完,请换一张");
        }
        LocalDateTime expire = coupon.getEndTime() == null
                ? LocalDateTime.now().plusDays(7)
                : coupon.getEndTime();
        couponUserMapper.insertUnused(couponId, customerId, owned + 1, expire);
        if (couponUserMapper.markUsed(couponId, customerId, orderId) == 0) {
            throw new BizException("优惠券不可用,请重新选择");
        }
        log.info("[订单] 优惠券首次使用即领取并核销 coupon={} customer={} seq={}",
                couponId, customerId, owned + 1);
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