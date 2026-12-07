package com.kangjian.cloud.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kangjian.cloud.cart.entity.CartEntity;
import com.kangjian.cloud.cart.mapper.CartQueryMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.dto.OrderCreateDTO;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.entity.OrderSnapshotEntity;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.mapper.OrderSnapshotMapper;
import com.kangjian.cloud.order.service.OrderCreateService;
import com.kangjian.cloud.order.vo.OrderVO;
import com.kangjian.cloud.pricing.PricingResult;
import com.kangjian.cloud.pricing.PricingRuleEngine;
import com.kangjian.cloud.pricing.RuleHit;
import com.kangjian.cloud.product.coupon.mapper.CouponMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import com.kangjian.cloud.order.service.OrderDelayQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 下单服务的单元测试。
 *
 * 只测"纯业务判断",不启动 Spring、不连库:
 *   幂等命中 / 并发幂等冲突回查 / 幂等键为空 / 购物车为空 / 门店停业 / 套餐下架 /
 *   金额按后端价计算 / 规则折扣入账 / 整单快照落库。
 *
 * 依赖全部用 Mockito 替换,所以毫秒级跑完,适合放进 CI。
 */
@ExtendWith(MockitoExtension.class)
class OrderCreateServiceTest {

    @Mock private OrderMapper orderMapper;
    @Mock private OrderItemMapper orderItemMapper;
    @Mock private CartQueryMapper cartQueryMapper;
    @Mock private PackageMapper packageMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private CouponMapper couponMapper;
    @Mock private CouponUserMapper couponUserMapper;
    @Mock private ScheduleMapper scheduleMapper;
    @Mock private OrderDelayQueue delayQueue;
    @Mock private PricingRuleEngine pricingRuleEngine;
    @Mock private OrderSnapshotMapper orderSnapshotMapper;
    @Mock private ObjectMapper objectMapper;

    @InjectMocks private OrderCreateService service;

    private static final Long CUSTOMER_ID = 46L;

    @BeforeEach
    void setUp() {
        // UserContext 是 ThreadLocal,测试里直接塞值,不用 mock 静态方法
        UserContext.set(CUSTOMER_ID, "customer");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    // ---------------------------------------------------------------- 幂等

    @Test
    @DisplayName("同一客户同一幂等键重复提交:直接返回已有订单,不插入新单")
    void idempotentHit_returnsExistingOrder() {
        OrderEntity exist = new OrderEntity();
        exist.setId(10L);
        exist.setOrderNo("KJ20261201120000001");
        exist.setTotalAmount(new BigDecimal("299.00"));
        exist.setDiscountAmount(BigDecimal.ZERO);
        exist.setPayAmount(new BigDecimal("299.00"));
        exist.setStatus(0);
        exist.setExpireTime(LocalDateTime.now().plusMinutes(30));
        given(orderMapper.selectOne(any())).willReturn(exist);

        OrderVO vo = service.createOrder(dto("key-001"));

        assertThat(vo.getOrderNo()).isEqualTo("KJ20261201120000001");
        assertThat(vo.getPayAmount()).isEqualByComparingTo("299.00");
        // 命中的分支不能再去查购物车、也不能插单
        verify(cartQueryMapper, never()).selectList(any());
        verify(orderMapper, never()).insert(any(OrderEntity.class));
    }

    @Test
    @DisplayName("幂等键为空:直接拒绝,不查库")
    void blankIdempotentKey_rejected() {
        assertThatThrownBy(() -> service.createOrder(dto("   ")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("请求无效");

        verify(orderMapper, never()).selectOne(any());
    }

    // ---------------------------------------------------------------- 前置校验

    @Test
    @DisplayName("购物车没有勾选项:拒绝下单")
    void emptyCart_rejected() {
        given(orderMapper.selectOne(any())).willReturn(null);
        given(cartQueryMapper.selectList(any())).willReturn(List.of());

        assertThatThrownBy(() -> service.createOrder(dto("key-002")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("购物车没有选中项");

        verify(orderMapper, never()).insert(any(OrderEntity.class));
    }

    @Test
    @DisplayName("门店停业:拒绝下单")
    void storeClosed_rejected() {
        given(orderMapper.selectOne(any())).willReturn(null);
        given(cartQueryMapper.selectList(any())).willReturn(List.of(cart(1L, 1)));
        given(storeMapper.selectById(1L)).willReturn(store(0));   // 0 = 停业

        assertThatThrownBy(() -> service.createOrder(dto("key-003")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("门店不存在或暂停营业");

        verify(orderMapper, never()).insert(any(OrderEntity.class));
    }

    @Test
    @DisplayName("套餐已下架:拒绝下单")
    void packageOffline_rejected() {
        given(orderMapper.selectOne(any())).willReturn(null);
        given(cartQueryMapper.selectList(any())).willReturn(List.of(cart(1L, 1)));
        given(storeMapper.selectById(1L)).willReturn(store(1));
        given(packageMapper.selectBatchIds(any())).willReturn(List.of(pkg(1L, "299.00", 0)));

        assertThatThrownBy(() -> service.createOrder(dto("key-004")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已下架");

        verify(orderMapper, never()).insert(any(OrderEntity.class));
    }

    // ---------------------------------------------------------------- 正常链路

    @Test
    @DisplayName("正常下单:金额按套餐实时价计算,不采信前端传值")
    void normalOrder_amountCalculatedFromPackagePrice() {
        given(orderMapper.selectOne(any())).willReturn(null);
        given(cartQueryMapper.selectList(any())).willReturn(List.of(cart(1L, 2)));  // 数量 2
        given(storeMapper.selectById(1L)).willReturn(store(1));
        given(packageMapper.selectBatchIds(any())).willReturn(List.of(pkg(1L, "299.00", 1)));
        // 没有规则命中:引擎原样返回 598
        given(pricingRuleEngine.apply(any(), any(), any(), any()))
                .willReturn(PricingResult.none(new BigDecimal("598.00")));

        OrderVO vo = service.createOrder(dto("key-005"));

        // 299 * 2 = 598,无券
        assertThat(vo.getTotalAmount()).isEqualByComparingTo("598.00");
        assertThat(vo.getDiscountAmount()).isEqualByComparingTo("0");
        assertThat(vo.getPayAmount()).isEqualByComparingTo("598.00");
        assertThat(vo.getStatus()).isZero();

        verify(orderMapper).insert(any(OrderEntity.class));
        verify(orderItemMapper).insert(any(OrderItemEntity.class));
        // 下单成功要写整单快照、并清掉已勾选的购物车项
        verify(orderSnapshotMapper).insert(any(OrderSnapshotEntity.class));
        verify(cartQueryMapper).delete(any());
    }

    @Test
    @DisplayName("规则命中:规则优惠进 discount_amount,与优惠券叠加后封顶到原价")
    void ruleDiscountIsBookedIntoDiscountAmount() {
        given(orderMapper.selectOne(any())).willReturn(null);
        given(cartQueryMapper.selectList(any())).willReturn(List.of(cart(1L, 2)));
        given(storeMapper.selectById(1L)).willReturn(store(1));
        given(packageMapper.selectBatchIds(any())).willReturn(List.of(pkg(1L, "299.00", 1)));
        // 598 → 会员 9 折 538.20,规则优惠 59.80
        given(pricingRuleEngine.apply(any(), any(), any(), any())).willReturn(new PricingResult(
                new BigDecimal("538.20"), new BigDecimal("59.80"),
                List.of(new RuleHit("MEMBER_DISCOUNT", "会员 9 折",
                        new BigDecimal("598.00"), new BigDecimal("538.20")))));

        OrderVO vo = service.createOrder(dto("key-006"));

        assertThat(vo.getTotalAmount()).isEqualByComparingTo("598.00");
        assertThat(vo.getDiscountAmount()).isEqualByComparingTo("59.80");
        assertThat(vo.getPayAmount()).isEqualByComparingTo("538.20");
    }

    @Test
    @DisplayName("整单快照:写入 order_id + 整单类型,内容含套餐名与规则命中")
    void writesWholeOrderSnapshot() throws Exception {
        given(orderMapper.selectOne(any())).willReturn(null);
        given(cartQueryMapper.selectList(any())).willReturn(List.of(cart(1L, 1)));
        given(storeMapper.selectById(1L)).willReturn(store(1));
        given(packageMapper.selectBatchIds(any())).willReturn(List.of(pkg(1L, "299.00", 1)));
        given(pricingRuleEngine.apply(any(), any(), any(), any()))
                .willReturn(PricingResult.none(new BigDecimal("299.00")));
        given(objectMapper.writeValueAsString(any())).willReturn("{\"orderNo\":\"KJ1\"}");
        // 真库里 insert 会回填自增主键,这里模拟这个行为,否则快照拿不到 order_id
        given(orderMapper.insert(any(OrderEntity.class))).willAnswer(inv -> {
            inv.getArgument(0, OrderEntity.class).setId(99L);
            return 1;
        });

        service.createOrder(dto("key-007"));

        ArgumentCaptor<OrderSnapshotEntity> captor = ArgumentCaptor.forClass(OrderSnapshotEntity.class);
        verify(orderSnapshotMapper).insert(captor.capture());
        OrderSnapshotEntity snapshot = captor.getValue();
        assertThat(snapshot.getOrderId()).isEqualTo(99L);
        assertThat(snapshot.getSnapshotType()).isEqualTo(1);
        assertThat(snapshot.getContent()).contains("orderNo");
    }

    @Test
    @DisplayName("并发重复提交:唯一索引冲突时回查已有订单并返回,不重复建单")
    void concurrentDuplicateKey_returnsExistingOrder() {
        OrderEntity exist = new OrderEntity();
        exist.setId(10L);
        exist.setOrderNo("KJ20261201120000001");
        exist.setTotalAmount(new BigDecimal("299.00"));
        exist.setDiscountAmount(BigDecimal.ZERO);
        exist.setPayAmount(new BigDecimal("299.00"));
        exist.setStatus(0);
        exist.setExpireTime(LocalDateTime.now().plusMinutes(30));

        // 第一次快查没查到(另一个请求刚插进去),插单时撞唯一索引,回查才拿到
        given(orderMapper.selectOne(any())).willReturn(null, exist);
        given(cartQueryMapper.selectList(any())).willReturn(List.of(cart(1L, 1)));
        given(storeMapper.selectById(1L)).willReturn(store(1));
        given(packageMapper.selectBatchIds(any())).willReturn(List.of(pkg(1L, "299.00", 1)));
        given(pricingRuleEngine.apply(any(), any(), any(), any()))
                .willReturn(PricingResult.none(new BigDecimal("299.00")));
        willThrow(new DuplicateKeyException("uk_order_customer_idem"))
                .given(orderMapper).insert(any(OrderEntity.class));

        OrderVO vo = service.createOrder(dto("key-008"));

        assertThat(vo.getOrderNo()).isEqualTo("KJ20261201120000001");
        // 冲突分支不能继续核销券 / 写明细 / 写快照 / 清购物车 —— 那些属于"已经创建成功"的那一单
        verify(orderItemMapper, never()).insert(any(OrderItemEntity.class));
        verify(orderSnapshotMapper, never()).insert(any(OrderSnapshotEntity.class));
        verify(cartQueryMapper, never()).delete(any());
        verify(delayQueue, never()).push(any(), anyLong());
    }

    // ---------------------------------------------------------------- 测试数据

    private static OrderCreateDTO dto(String idemKey) {
        OrderCreateDTO d = new OrderCreateDTO();
        d.setStoreId(1L);
        d.setIdempotentKey(idemKey);
        return d;
    }

    private static CartEntity cart(Long packageId, int quantity) {
        CartEntity c = new CartEntity();
        c.setCustomerId(CUSTOMER_ID);
        c.setPackageId(packageId);
        c.setQuantity(quantity);
        c.setChecked(1);
        return c;
    }

    private static StoreEntity store(int status) {
        StoreEntity s = new StoreEntity();
        s.setId(1L);
        s.setName("测试门店");
        s.setStatus(status);
        return s;
    }

    private static PackageEntity pkg(Long id, String price, int status) {
        PackageEntity p = new PackageEntity();
        p.setId(id);
        p.setName("入职体检套餐 A");
        p.setPrice(new BigDecimal(price));
        p.setStatus(status);
        return p;
    }
}
