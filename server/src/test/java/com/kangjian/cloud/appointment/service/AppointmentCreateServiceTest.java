package com.kangjian.cloud.appointment.service;

import com.kangjian.cloud.appointment.dto.AppointmentCreateDTO;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.vo.AppointmentVO;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 约号服务的单元测试。
 *
 * 覆盖:
 *   1. 未支付订单不能约
 *   2. 同一订单重复提交返回原预约(幂等)
 *   3. 号源满了要拒绝,并且不写预约单
 *   4. 身份证/手机号脱敏(纯函数,直接断言输出)
 */
@ExtendWith(MockitoExtension.class)
class AppointmentCreateServiceTest {

    @Mock private AppointmentMapper appointmentMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private OrderItemMapper orderItemMapper;
    @Mock private ScheduleMapper scheduleMapper;
    @Mock private ScheduleStockService scheduleStockService;
    @Mock private PackageMapper packageMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private AppointmentDuplicateChecker duplicateChecker;

    @InjectMocks private AppointmentCreateService service;

    private static final Long CUSTOMER_ID = 46L;

    @BeforeEach
    void setUp() {
        UserContext.set(CUSTOMER_ID, "customer");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("订单不存在:拒绝预约")
    void orderNotFound_rejected() {
        given(orderMapper.selectOne(any())).willReturn(null);

        assertThatThrownBy(() -> service.create(dto()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("订单不存在");
    }

    @Test
    @DisplayName("订单未支付:拒绝预约")
    void unpaidOrder_rejected() {
        given(orderMapper.selectOne(any())).willReturn(order(0));       // 0 = 待支付

        assertThatThrownBy(() -> service.create(dto()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("只有已支付的订单可以预约体检");

        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("重复提交同一条明细:返回已存在的有效预约,不重复占号")
    void duplicateSubmit_returnsExisting() {
        given(orderMapper.selectOne(any())).willReturn(order(1));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item()));
        AppointmentEntity exist = new AppointmentEntity();
        exist.setId(9L);
        exist.setApptNo("AP20261201120000001");
        exist.setMemberName("张三");
        exist.setStatus(0);
        given(appointmentMapper.selectOne(any())).willReturn(exist);

        AppointmentVO vo = service.create(dto());

        assertThat(vo.getApptNo()).isEqualTo("AP20261201120000001");
        // 没有扣号源、没有插新单
        verify(scheduleStockService, never()).deduct(anyLong(), anyInt());
        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("号源已约满:拒绝,且不生成预约单")
    void scheduleFull_rejected() {
        given(orderMapper.selectOne(any())).willReturn(order(1));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item()));
        given(appointmentMapper.selectOne(any())).willReturn(null);
        given(appointmentMapper.selectList(any())).willReturn(List.of());
        given(scheduleMapper.selectOne(any())).willReturn(schedule());
        // 号源层抛"已约满" = Redis 预扣与库条件更新都没拿到号
        doThrow(new BizException("该时段已约满,请换一个时段"))
                .when(scheduleStockService).deduct(anyLong(), anyInt());

        assertThatThrownBy(() -> service.create(dto()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已约满");

        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    // ---------------------------------------------------------------- 一单多套餐(P0-2)

    @Test
    @DisplayName("一单多套餐:第二条明细能接着约,不受订单已是「已预约」影响")
    void multiItem_secondItemCanStillBook() {
        // 订单已经是 2(第一条明细约过了),第二条明细照样要能约
        given(orderMapper.selectOne(any())).willReturn(order(2));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item(), item2()));
        // 第一条明细(200)已有有效预约,第二条(201)没有
        AppointmentEntity firstAppt = new AppointmentEntity();
        firstAppt.setId(9L);
        firstAppt.setOrderItemId(200L);
        firstAppt.setStatus(0);
        given(appointmentMapper.selectList(any())).willReturn(List.of(firstAppt));
        given(appointmentMapper.selectOne(any())).willReturn(null);
        given(scheduleMapper.selectOne(any())).willReturn(schedule());

        AppointmentVO vo = service.create(dto());

        assertThat(vo).isNotNull();
        // 关键:约的是第二条明细的套餐(2),不是第一条的(1)
        ArgumentCaptor<AppointmentEntity> captor = ArgumentCaptor.forClass(AppointmentEntity.class);
        verify(appointmentMapper).insert(captor.capture());
        assertThat(captor.getValue().getOrderItemId()).isEqualTo(201L);
        assertThat(captor.getValue().getPackageId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("一单多套餐:所有明细都约过了,再约要明确报错")
    void multiItem_allBooked_rejected() {
        given(orderMapper.selectOne(any())).willReturn(order(2));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item(), item2()));
        AppointmentEntity a1 = new AppointmentEntity();
        a1.setOrderItemId(200L);
        a1.setStatus(0);
        AppointmentEntity a2 = new AppointmentEntity();
        a2.setOrderItemId(201L);
        a2.setStatus(0);
        given(appointmentMapper.selectList(any())).willReturn(List.of(a1, a2));

        assertThatThrownBy(() -> service.create(dto()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("都已预约");

        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("指定 orderItemId:约的就是那条明细")
    void explicitOrderItemId_booksThatItem() {
        given(orderMapper.selectOne(any())).willReturn(order(1));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item(), item2()));
        given(appointmentMapper.selectOne(any())).willReturn(null);
        given(scheduleMapper.selectOne(any())).willReturn(schedule());

        AppointmentCreateDTO d = dto();
        d.setOrderItemId(201L);
        service.create(d);

        ArgumentCaptor<AppointmentEntity> captor = ArgumentCaptor.forClass(AppointmentEntity.class);
        verify(appointmentMapper).insert(captor.capture());
        assertThat(captor.getValue().getOrderItemId()).isEqualTo(201L);
    }

    @Test
    @DisplayName("指定 orderItemId 但不属于本订单:拒绝(防越权约别人的明细)")
    void explicitOrderItemId_notOwned_rejected() {
        given(orderMapper.selectOne(any())).willReturn(order(1));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item()));

        AppointmentCreateDTO d = dto();
        d.setOrderItemId(999L);      // 不在本订单的明细里

        assertThatThrownBy(() -> service.create(d))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不属于该订单");

        verify(appointmentMapper, never()).insert(any(AppointmentEntity.class));
    }

    // ---------------------------------------------------------------- 并发(唯一索引)

    @Test
    @DisplayName("约号成功:先扣号源、写预约单,最后条件更新订单状态")
    void create_claimsOrderBeforeBooking() {
        given(orderMapper.selectOne(any())).willReturn(order(1));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item()));
        given(appointmentMapper.selectOne(any())).willReturn(null);
        given(appointmentMapper.selectList(any())).willReturn(List.of());
        given(scheduleMapper.selectOne(any())).willReturn(schedule());
        // 扣号源是 void:不抛异常即视为成功

        AppointmentVO vo = service.create(dto());

        assertThat(vo).isNotNull();
        // 顺序就是并发正确性:必须"先扣号、再插单"。谁把顺序颠倒,这条立刻红。
        InOrder inOrder = inOrder(scheduleStockService, appointmentMapper);
        inOrder.verify(scheduleStockService).deduct(anyLong(), anyInt());
        inOrder.verify(appointmentMapper).insert(any(AppointmentEntity.class));
        // 订单状态只由条件更新改,末尾不该有全字段回写(会覆盖并发的取消/退款)
        verify(orderMapper, never()).updateById(any(OrderEntity.class));
    }

    @Test
    @DisplayName("并发撞唯一索引:返回对手已生成的预约,不重复扣号源")
    void create_lostRace_returnsWinnerAppointment() {
        given(orderMapper.selectOne(any())).willReturn(order(1));
        given(orderItemMapper.selectList(any())).willReturn(List.of(item()));
        given(appointmentMapper.selectList(any())).willReturn(List.of());
        // 第一次是④的幂等查询(查不到),第二次是撞索引后的加锁回查(查到对手写的单)
        AppointmentEntity winner = new AppointmentEntity();
        winner.setId(11L);
        winner.setApptNo("AP20261206120000009");
        winner.setMemberName("张三");
        winner.setStatus(0);
        given(appointmentMapper.selectOne(any())).willReturn(null, winner);
        given(scheduleMapper.selectOne(any())).willReturn(schedule());
        // 唯一索引拦下后到的那一个
        doThrow(new DuplicateKeyException("uk_appt_active_order_item"))
                .when(appointmentMapper).insert(any(AppointmentEntity.class));

        AppointmentVO vo = service.create(dto());

        assertThat(vo.getApptNo()).isEqualTo("AP20261206120000009");
    }

    // ---------------------------------------------------------------- 脱敏(纯函数)

    @Test
    @DisplayName("身份证脱敏:只保留前 3 后 4,输出长度固定 15")
    void maskIdCard_keepsHeadAndTailOnly() {
        String masked = AppointmentCreateService.maskIdCard("110101199003071234");

        assertThat(masked).isEqualTo("110********1234");
        assertThat(masked).hasSize(15);
    }

    @Test
    @DisplayName("身份证过短:整段打码,绝不落明文")
    void maskIdCard_tooShort_fullyMasked() {
        assertThat(AppointmentCreateService.maskIdCard("12345678")).isEqualTo("****");
    }

    @Test
    @DisplayName("手机号脱敏:138****1234")
    void maskPhone_masksMiddleFour() {
        assertThat(AppointmentCreateService.maskPhone("13800001234")).isEqualTo("138****1234");
    }

    // ---------------------------------------------------------------- 测试数据

    private static AppointmentCreateDTO dto() {
        AppointmentCreateDTO d = new AppointmentCreateDTO();
        d.setOrderNo("KJ20261201120000001");
        d.setDate("2026-12-03");
        d.setTimeSlot("07:30-08:30");
        d.setMemberName("张三");
        d.setIdCard("110101199003071234");
        d.setPhone("13800001234");
        return d;
    }

    private static OrderEntity order(int status) {
        OrderEntity o = new OrderEntity();
        o.setId(100L);
        o.setOrderNo("KJ20261201120000001");
        o.setCustomerId(CUSTOMER_ID);
        o.setStoreId(1L);
        o.setStatus(status);
        return o;
    }

    private static OrderItemEntity item() {
        OrderItemEntity i = new OrderItemEntity();
        i.setId(200L);
        i.setOrderId(100L);
        i.setPackageId(1L);
        i.setPackageName("入职体检套餐 A");
        return i;
    }

    /** 同一订单的第二条明细(另一个套餐) */
    private static OrderItemEntity item2() {
        OrderItemEntity i = new OrderItemEntity();
        i.setId(201L);
        i.setOrderId(100L);
        i.setPackageId(2L);
        i.setPackageName("入职体检套餐 B");
        return i;
    }

    private static ScheduleEntity schedule() {
        ScheduleEntity s = new ScheduleEntity();
        s.setId(300L);
        s.setPackageId(1L);
        s.setStoreId(1L);
        s.setExamDate(LocalDate.parse("2026-12-03"));
        s.setTimeSlot("07:30-08:30");
        s.setStatus(1);
        return s;
    }
}
