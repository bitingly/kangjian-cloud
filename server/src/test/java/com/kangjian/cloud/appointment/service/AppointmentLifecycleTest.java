package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.security.UserContext;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppointmentLifecycleTest {

    private static final long APPOINTMENT_ID = 10L;
    private static final long CUSTOMER_ID = 20L;
    private static final long ORIGINAL_SCHEDULE = 30L;
    private static final long TARGET_SCHEDULE = 40L;
    private static final String TARGET_DATE = "2027-01-05";
    private static final String TARGET_SLOT = "09:00-10:00";

    private final AppointmentMapper appointmentMapper = mock(AppointmentMapper.class, CALLS_REAL_METHODS);
    @Mock private OrderMapper orderMapper;
    @Mock private ScheduleMapper scheduleMapper;
    @Mock private ScheduleStockService stock;
    @Mock private AppointmentDuplicateChecker duplicateChecker;

    private AppointmentCancelService cancelService;
    private AppointmentRescheduleService rescheduleService;

    @BeforeAll
    static void initMybatisMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                AppointmentEntity.class);
    }

    @BeforeEach
    void setUp() {
        UserContext.set(CUSTOMER_ID, "customer");
        cancelService = new AppointmentCancelService(appointmentMapper, orderMapper, stock);
        rescheduleService = new AppointmentRescheduleService(appointmentMapper, scheduleMapper, stock, duplicateChecker);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void duplicateCancellationFromSameSnapshotReturnsStockOnlyOnce() {
        readSnapshot(0);
        // Both requests observed status 0 before either attempted its write.
        doReturn(1, 0).when(appointmentMapper).update(any(AppointmentEntity.class), any());
        doReturn(0L).when(appointmentMapper).selectCount(any());

        cancelService.cancel(APPOINTMENT_ID, "  change of plans  ");
        assertThatThrownBy(() -> cancelService.cancel(APPOINTMENT_ID, "duplicate"))
                .isInstanceOf(BizException.class);

        verify(appointmentMapper).update(argThat(change -> change.getStatus() == 2
                && "change of plans".equals(change.getCancelReason())), argThat(where -> matchesSnapshot(where, 0)));
        verify(stock).release(ORIGINAL_SCHEDULE, 1);
        verify(orderMapper).updateById(argThat((OrderEntity order) -> order.getId() == 50L && order.getStatus() == 1));
    }

    @Test
    void cancellationLosingToASecondRescheduleLeavesStockAndOrderAlone() {
        readSnapshot(3);
        doReturn(0).when(appointmentMapper).update(any(AppointmentEntity.class), any());

        assertThatThrownBy(() -> cancelService.cancel(APPOINTMENT_ID, null))
                .isInstanceOf(BizException.class);

        verify(appointmentMapper).update(any(AppointmentEntity.class), argThat(where -> matchesSnapshot(where, 3)));
        verifyNoInteractions(stock, orderMapper);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void rescheduleLosingOriginalSnapshotLeavesBothSchedulesAlone(int originalStatus) {
        readSnapshot(originalStatus);
        allowTarget();
        doReturn(0).when(appointmentMapper).update(any(AppointmentEntity.class), any());

        assertThatThrownBy(() -> rescheduleService.reschedule(APPOINTMENT_ID, TARGET_DATE, TARGET_SLOT))
                .isInstanceOf(BizException.class);

        verify(appointmentMapper).update(any(AppointmentEntity.class),
                argThat(where -> matchesSnapshot(where, originalStatus)));
        verifyNoInteractions(stock);
    }

    @Test
    void rescheduleClaimsOriginalScheduleBeforeDeductingAndReleasing() {
        readSnapshot(3);
        allowTarget();
        doReturn(1).when(appointmentMapper).update(any(AppointmentEntity.class), any());
        AppointmentEntity moved = new AppointmentEntity();
        moved.setScheduleId(TARGET_SCHEDULE);
        doReturn(moved).when(appointmentMapper).selectById(APPOINTMENT_ID);

        assertThat(rescheduleService.reschedule(APPOINTMENT_ID, TARGET_DATE, TARGET_SLOT)).isSameAs(moved);

        InOrder order = inOrder(appointmentMapper, stock);
        order.verify(appointmentMapper).update(argThat(change -> change.getScheduleId() == TARGET_SCHEDULE
                        && change.getStatus() == 3 && LocalDate.parse(TARGET_DATE).equals(change.getExamDate())
                        && TARGET_SLOT.equals(change.getTimeSlot())),
                argThat(where -> matchesSnapshot(where, 3)));
        order.verify(stock).deduct(TARGET_SCHEDULE, 1);
        order.verify(stock).release(ORIGINAL_SCHEDULE, 1);
    }

    private void readSnapshot(int status) {
        AppointmentEntity original = new AppointmentEntity();
        original.setId(APPOINTMENT_ID);
        original.setCustomerId(CUSTOMER_ID);
        original.setScheduleId(ORIGINAL_SCHEDULE);
        original.setOrderId(50L);
        original.setStatus(status);
        doReturn(original).when(appointmentMapper).selectOne(any());
        // Model an unconditional update succeeding against the same row.
        lenient().doReturn(1).when(appointmentMapper).updateById(any(AppointmentEntity.class));
    }

    private void allowTarget() {
        ScheduleEntity target = new ScheduleEntity();
        target.setId(TARGET_SCHEDULE);
        when(scheduleMapper.selectOne(any())).thenReturn(target);
    }

    private static boolean matchesSnapshot(Object where, int status) {
        if (!(where instanceof LambdaUpdateWrapper<?> conditions)) {
            return false;
        }
        String sql = conditions.getSqlSegment();
        // Check bound values against their columns so a status-only guard can't pass.
        assertCondition(conditions, sql, "id", APPOINTMENT_ID);
        assertCondition(conditions, sql, "customer_id", CUSTOMER_ID);
        assertCondition(conditions, sql, "status", status);
        assertCondition(conditions, sql, "schedule_id", ORIGINAL_SCHEDULE);
        return true;
    }

    private static void assertCondition(LambdaUpdateWrapper<?> conditions, String sql, String column, Object value) {
        var match = Pattern.compile("\\b" + column + " = #\\{ew\\.paramNameValuePairs\\.(\\w+)}")
                .matcher(sql);
        assertThat(match.find()).as("%s is guarded in %s", column, sql).isTrue();
        assertThat(conditions.getParamNameValuePairs().get(match.group(1))).isEqualTo(value);
    }
}
