package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kangjian.cloud.cart.entity.CartEntity;
import com.kangjian.cloud.cart.mapper.CartQueryMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.dto.OrderCreateDTO;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.entity.OrderSnapshotEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.mapper.OrderSnapshotMapper;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.vo.OrderVO;
import com.kangjian.cloud.pricing.PricingResult;
import com.kangjian.cloud.pricing.PricingRuleEngine;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 提交订单。
 *
 * <p>商品来自购物车勾选项,金额由后端按套餐实时价计算 —— 前端传的商品和金额一律不信。
 * 金额构成是三段:套餐原价 → 定价规则链(会员折扣/满减/门店活动)→ 优惠券,
 * 每一段的明细都随整单快照落库(oms_order_snapshot),事后能回答"这单为什么收这个价"。
 *
 * <p>订单、明细、核销优惠券、快照、清购物车五步在同一事务里。
 *
 * <p>幂等键 + 唯一索引 uk_order_customer_idem(customer_id, idempotent_key):
 * 同一用户重复提交只产生一笔订单,不同用户用同一个 key 互不影响。
 * 顺序提交走"快查命中直接返回";并发提交由唯一索引拦下,在事务内捕获后回查已有订单返回。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCreateService {

    /** 支付超时时间(分钟) */
    private static final int PAY_TIMEOUT_MINUTES = 30;
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 快照类型:1 整单(表上 uk_snapshot_order_type 保证一单一类型只有一条) */
    private static final int SNAPSHOT_WHOLE_ORDER = 1;

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final CartQueryMapper cartQueryMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final CouponMapper couponMapper;
    /** 用户券实例(核销用) */
    private final CouponUserMapper couponUserMapper;
    private final ScheduleMapper scheduleMapper;
    /** 下单成功后把到期时间推进延迟队列,由它精准触发超时关单 */
    private final OrderDelayQueue delayQueue;
    /** 定价规则链(mkt_rule 里的 QLExpress 脚本) */
    private final PricingRuleEngine pricingRuleEngine;
    /** 整单快照,只写不读 */
    private final OrderSnapshotMapper orderSnapshotMapper;
    private final ObjectMapper objectMapper;

    @Transactional(rollbackFor = Exception.class)
    public OrderVO createOrder(OrderCreateDTO dto) {
        Long customerId = UserContext.getUserId();
        String idemKey = dto.getIdempotentKey() == null ? "" : dto.getIdempotentKey().trim();
        if (idemKey.isEmpty()) {
            throw new BizException("请求无效,请刷新页面后重试");
        }

        // ① 幂等快查:已经下过单就直接返回那笔订单。
        //    必须带 customer_id —— 幂等键是前端生成、接口是开放的,不带就可能拿到别人的订单。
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
            item.setPackageName(p.getName());     // 快照:套餐名
            item.setStoreId(dto.getStoreId());
            item.setSubPrice(subPrice);           // 快照:单价
            item.setQuantity(c.getQuantity());
            item.setAmount(amount);
            items.add(item);
        }

        // ⑤ 定价规则链:会员折扣 / 满减 / 门店活动 —— 按 mkt_rule.priority 依次作用在原价上。
        //    引擎内部已做完整兜底(异常跳过、只降不升、不为负、超时),这里拿到的一定是合法金额。
        PricingResult pricing = pricingRuleEngine.apply(total, dto.getStoreId(), customerId, packageIds);

        // ⑥ 优惠券:门槛按【套餐原价】判断,不与规则链的结果叠加判断 ——
        //    否则规则先打了 8 折,一张"满 500 可用"的券就会因为折后 400 而被拒,用户无法理解。
        BigDecimal couponDiscount = calcDiscount(dto.getCouponId(), total);

        // ⑦ 金额三段合账:规则优惠 + 券优惠,封顶到原价(不会出现负数应付,也不会 discount > total)
        BigDecimal discount = pricing.discount().add(couponDiscount).min(total);
        BigDecimal payAmount = total.subtract(discount).max(BigDecimal.ZERO);

        // ⑧ 插订单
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
        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException e) {
            // 并发重复提交:两个请求都没查到已有单,同时插,唯一索引 uk_order_customer_idem 干掉一个。
            // 在【同一事务内】捕获是可行的,因为:
            //   1) 失败的那条 INSERT 只回滚它自己这一条语句(InnoDB 语句级回滚),事务仍然可用;
            //   2) 订单是本次事务的第一个写操作(券核销、明细、快照都在它之后),
            //      所以此刻库里没有需要撤销的东西,回查后正常提交即可。
            // 若冲突来自 uk_order_no(同一秒内订单号随机位碰撞,概率 1/1000),按幂等键回查不到,
            // 此时只能让用户重试 —— 换订单号重插会把"重复下单"和"订单号重复"两件事混在一起。
            //
            // 回查必须用【加锁读】(`for share`),不能用普通 SELECT:
            // MySQL 默认隔离级别是 REPEATABLE READ,本事务在开头的幂等快查已经建立了一个
            // 一致性快照;并发事务后提交的那行对普通 SELECT 不可见,回查会返回 null,
            // 于是把"应该返回已有订单"退化成"下单冲突,请稍后重试"。
            // 加锁读总是读最新已提交版本(FOR SHARE 只加共享锁,不阻塞其它读),
            // 拿到的一定是让本次插入撞键的那一行。
            OrderEntity conflict = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                    .eq(OrderEntity::getCustomerId, customerId)
                    .eq(OrderEntity::getIdempotentKey, idemKey)
                    .last("limit 1 for share"));
            if (conflict != null) {
                log.info("[订单] 并发幂等命中 customer={} key={} orderNo={}",
                        customerId, idemKey, conflict.getOrderNo());
                return toVo(conflict);
            }
            log.warn("[订单] 唯一索引冲突但回查不到同幂等键订单 customer={} key={} cause={}",
                    customerId, idemKey, e.getMessage());
            throw new BizException("下单冲突,请稍后重试");
        }
        // insert 之后 order.getId() 才有值(自增主键回填)

        // ⑧.5 核销优惠券
        //   放在插订单之后:核销要把 order_id 写进 mkt_coupon_user,能反查是哪笔订单用的券。
        //   核销失败抛业务异常,整个事务回滚,不会出现"券扣了但订单没成"或反过来。
        if (order.getCouponId() != null) {
            consumeCoupon(order.getCouponId(), customerId, order.getId());
        }

        // ⑨ 插明细(此时才有 orderId)
        for (OrderItemEntity item : items) {
            item.setOrderId(order.getId());
            orderItemMapper.insert(item);
        }

        // ⑩ 整单快照:价格源头(套餐当时价、规则命中、券)一次性固化,后续套餐/规则怎么改都不影响这单的凭据
        writeSnapshot(order, store, items, pricing, couponDiscount);

        // ⑪ 下单不扣号源:用户还没付款,占了号会让别人约不到,而超时关单还要把号还回去(容易漏)。
        //    号源在约号时才扣,那里有"扣减失败就回滚整单"的完整校验。
        // ⑫ 清购物车勾选项(事务内:订单失败则购物车保留,用户可重试)
        cartQueryMapper.delete(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getCustomerId, customerId)
                .eq(CartEntity::getChecked, 1));

        log.info("[订单] 创建成功 customer={} orderNo={} total={} ruleDiscount={} couponDiscount={} pay={} items={}",
                customerId, order.getOrderNo(), total, pricing.discount(), couponDiscount, payAmount, items.size());

        // ⑬ 到期时间写进延迟队列:到期后由 OrderTimeoutService 精准触发关单。
        //    入队失败不影响下单(内部已 catch),扫表任务会兜底。
        delayQueue.push(order.getOrderNo(),
                order.getExpireTime().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());

        return toVo(order);
    }

    /**
     * 写整单快照。
     *
     * <p>序列化失败只记录错误、不抛异常:快照是审计辅助,不能因为一个 JSON 问题
     * 让用户付不了款(这里的 Map 只装基本类型,失败意味着代码 bug,ERROR 日志足够被发现)。
     */
    private void writeSnapshot(OrderEntity order, StoreEntity store, List<OrderItemEntity> items,
                               PricingResult pricing, BigDecimal couponDiscount) {
        Map<String, Object> content = new LinkedHashMap<>(8);
        content.put("orderNo", order.getOrderNo());
        content.put("storeId", order.getStoreId());
        content.put("storeName", store == null ? null : store.getName());
        content.put("totalAmount", order.getTotalAmount());
        content.put("discountAmount", order.getDiscountAmount());
        content.put("payAmount", order.getPayAmount());
        content.put("couponId", order.getCouponId());
        content.put("couponDiscount", couponDiscount);
        content.put("ruleDiscount", pricing.discount());
        content.put("items", items.stream().map(i -> {
            Map<String, Object> row = new LinkedHashMap<>(5);
            row.put("packageId", i.getPackageId());
            row.put("packageName", i.getPackageName());
            row.put("subPrice", i.getSubPrice());
            row.put("quantity", i.getQuantity());
            row.put("amount", i.getAmount());
            return row;
        }).toList());
        // 规则命中明细:规则改动/停用之后,这是唯一能还原"当时怎么算的"证据
        content.put("ruleHits", pricing.hits());

        String json;
        try {
            json = objectMapper.writeValueAsString(content);
        } catch (JsonProcessingException e) {
            log.error("[订单] 整单快照序列化失败,本单无快照 orderNo={}", order.getOrderNo(), e);
            return;
        }

        OrderSnapshotEntity snapshot = new OrderSnapshotEntity();
        snapshot.setOrderId(order.getId());
        snapshot.setSnapshotType(SNAPSHOT_WHOLE_ORDER);
        snapshot.setContent(json);
        orderSnapshotMapper.insert(snapshot);
    }

    /** 优惠券抵扣金额(不可用直接抛业务异常)。只做校验,真正核销在 consumeCoupon */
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
     * 核销优惠券,基于 mkt_coupon_user 用户券实例。
     *
     * <p>先原子条件更新(影响行数 > 0 即核销成功,并发下同一张券只会被改一次);
     * 0 行时按"首次使用即领取"补发一张,再核销;仍为 0 则抛异常,整个下单事务回滚。
     *
     * <p>补发撞 uk_coupon_customer_seq 不重试,让异常冒到全局处理器:
     * 宁可让用户重试,也不能让同一张券被用两次。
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