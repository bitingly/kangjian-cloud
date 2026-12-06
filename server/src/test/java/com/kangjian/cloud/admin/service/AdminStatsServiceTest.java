package com.kangjian.cloud.admin.service;

import com.kangjian.cloud.admin.mapper.AdminStatsMapper;
import com.kangjian.cloud.admin.vo.StatItemVO;
import com.kangjian.cloud.admin.vo.StatStoreVO;
import com.kangjian.cloud.admin.vo.StatSummaryVO;
import com.kangjian.cloud.admin.vo.StatTrendVO;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;

/**
 * 看板服务的契约测试:响应键名必须和 Stats.vue / Dashboard.vue 读的一致,
 * 金额与笔数来自 SQL 聚合(这里用 mock 喂回去)。
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class AdminStatsServiceTest {

    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM-dd");

    @Mock private AdminStatsMapper statsMapper;
    @Mock private AppointmentMapper appointmentMapper;
    @Mock private CustomerMapper customerMapper;
    @Mock private CheckinMapper checkinMapper;
    @Mock private StoreMapper storeMapper;

    @InjectMocks private AdminStatsService service;

    private static StatSummaryVO summary(long cnt, String amt) {
        StatSummaryVO v = new StatSummaryVO();
        v.setCnt(cnt);
        v.setAmt(new BigDecimal(amt));
        return v;
    }

    private static StatTrendVO trend(String label, long cnt, String amt) {
        StatTrendVO v = new StatTrendVO();
        v.setLabel(label);
        v.setCnt(cnt);
        v.setAmt(amt == null ? null : new BigDecimal(amt));
        return v;
    }

    @Test
    void dashboard_fillsZeroForDaysWithoutOrders() {
        given(statsMapper.countAndPaidAmount(any(), any(), anyList())).willReturn(summary(3, "799.00"));
        // 只有今天有单,其余 6 天必须补 0,否则前端折线会断
        given(statsMapper.countOrderByDay(any(), any()))
                .willReturn(List.of(trend(LocalDate.now().format(MD), 3, null)));
        given(appointmentMapper.selectCount(any())).willReturn(5L);
        given(checkinMapper.selectCount(any())).willReturn(2L);

        Map<String, Object> r = service.dashboard();

        assertThat((List<String>) r.get("weekDates")).hasSize(7);
        List<Long> series = (List<Long>) r.get("weekTrend");
        assertThat(series).hasSize(7);
        assertThat(series.get(6)).isEqualTo(3L);           // 今天
        assertThat(series.subList(0, 6)).containsOnly(0L); // 前 6 天补零
        assertThat(r.get("todayOrders")).isEqualTo(3L);
        assertThat(r.get("todayAmount")).isEqualTo(new BigDecimal("799.00"));
        assertThat(r.get("todayAppointments")).isEqualTo(5L);
        assertThat(r.get("checkedIn")).isEqualTo(2L);
    }

    @Test
    void overview_computesAverageFromAggregate() {
        given(statsMapper.sumPaidSummary(anyList())).willReturn(summary(31, "14716.00"));
        given(customerMapper.selectCount(any())).willReturn(40L);
        given(appointmentMapper.selectCount(any())).willReturn(10L);
        given(checkinMapper.selectCount(any())).willReturn(5L);

        Map<String, Object> r = service.overview();

        assertThat(r.get("totalOrders")).isEqualTo(31L);
        assertThat(r.get("totalAmount")).isEqualTo(new BigDecimal("14716.00"));
        assertThat(r.get("avgOrderAmount")).isEqualTo(new BigDecimal("474.71"));
        assertThat(r.get("checkinRate")).isEqualTo(50.0D);
        assertThat(r.get("totalCustomers")).isEqualTo(40L);
    }

    @Test
    void overview_toleratesNoPaidOrders() {
        given(statsMapper.sumPaidSummary(anyList())).willReturn(summary(0, "0"));
        given(customerMapper.selectCount(any())).willReturn(0L);
        given(appointmentMapper.selectCount(any())).willReturn(0L);
        given(checkinMapper.selectCount(any())).willReturn(0L);

        Map<String, Object> r = service.overview();

        assertThat(r.get("avgOrderAmount")).isEqualTo(BigDecimal.ZERO);
        assertThat(r.get("checkinRate")).isEqualTo(0D);
    }

    @Test
    void detail_exposesKeysFrontendExpects() {
        StatItemVO pkg = new StatItemVO();
        pkg.setName("入职体检套餐 A");
        pkg.setCnt(18L);
        pkg.setAmt(new BigDecimal("5382.00"));
        given(statsMapper.selectPackageRank(anyList(), anyInt())).willReturn(List.of(pkg));

        StatStoreVO store = new StatStoreVO();
        store.setStoreId(1L);
        store.setCnt(31L);
        store.setAmt(new BigDecimal("14716.00"));
        given(statsMapper.selectStoreRank(anyList())).willReturn(List.of(store));

        StoreEntity s = new StoreEntity();
        s.setId(1L);
        s.setName("中心店");
        given(storeMapper.selectList(any())).willReturn(List.of(s));

        given(statsMapper.sumAmountByMonth(anyList(), any()))
                .willReturn(List.of(trend(LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM")), 3, "100.00")));

        Map<String, Object> r = service.detail();

        // Stats.vue 读的是 detail.packageRank —— 键名写错这一块就会静默空白
        assertThat(r).containsKeys("packageRank", "storeRank", "monthTrend");
        assertThat(r).doesNotContainKey("rank");

        List<Map<String, Object>> rank = (List<Map<String, Object>>) r.get("packageRank");
        assertThat(rank).hasSize(1);
        // 表格列 prop 是 name / count / amount
        assertThat(rank.get(0))
                .containsEntry("name", "入职体检套餐 A")
                .containsEntry("count", 18L)
                .containsEntry("amount", new BigDecimal("5382.00"));

        List<Map<String, Object>> stores = (List<Map<String, Object>>) r.get("storeRank");
        assertThat(stores.get(0))
                .containsEntry("name", "中心店")
                .containsEntry("count", 31L);

        // 6 个月序列齐全,没数据的月份补 0
        Map<String, Object> monthTrend = (Map<String, Object>) r.get("monthTrend");
        assertThat((List<String>) monthTrend.get("months")).hasSize(6);
        assertThat((List<BigDecimal>) monthTrend.get("amounts"))
                .hasSize(6)
                .endsWith(new BigDecimal("100.00"));
    }

    @Test
    void detail_fallsBackToStoreIdWhenStoreMissing() {
        given(statsMapper.selectPackageRank(anyList(), anyInt())).willReturn(List.of());
        StatStoreVO store = new StatStoreVO();
        store.setStoreId(9L);
        store.setCnt(2L);
        store.setAmt(new BigDecimal("200.00"));
        given(statsMapper.selectStoreRank(anyList())).willReturn(List.of(store));
        given(storeMapper.selectList(any())).willReturn(new ArrayList<>());
        given(statsMapper.sumAmountByMonth(anyList(), any())).willReturn(List.of());

        Map<String, Object> r = service.detail();

        List<Map<String, Object>> stores = (List<Map<String, Object>>) r.get("storeRank");
        assertThat(stores.get(0)).containsEntry("name", "门店9");
    }
}
