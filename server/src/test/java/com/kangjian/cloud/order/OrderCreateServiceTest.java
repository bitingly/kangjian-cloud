package com.kangjian.cloud.order;

import com.kangjian.cloud.cart.entity.CartEntity;
import com.kangjian.cloud.cart.mapper.CartQueryMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.dto.OrderCreateDTO;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.CouponUserMapper;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.order.service.OrderCreateService;
import com.kangjian.cloud.order.vo.OrderVO;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 下单服务的单元测试。
 *
 * 只测"纯业务判断",不启动 Spring、不连库:
 *   幂等命中 / 幂等键为空 / 购物车为空 / 门店停业 / 套餐下架 / 金额按后端价计算。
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

        OrderVO vo = service.createOrder(dto("key-005"));

        // 299 * 2 = 598,无券
        assertThat(vo.getTotalAmount()).isEqualByComparingTo("598.00");
        assertThat(vo.getDiscountAmount()).isEqualByComparingTo("0");
        assertThat(vo.getPayAmount()).isEqualByComparingTo("598.00");
        assertThat(vo.getStatus()).isZero();

        verify(orderMapper).insert(any(OrderEntity.class));
        verify(orderItemMapper).insert(any(OrderItemEntity.class));
        // 下单成功要清掉已勾选的购物车项
        verify(cartQueryMapper).delete(any());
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
