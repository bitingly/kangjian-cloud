package com.kangjian.cloud.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.admin.mapper.AdminStatsMapper;
import com.kangjian.cloud.admin.vo.StatItemVO;
import com.kangjian.cloud.admin.vo.StatStoreVO;
import com.kangjian.cloud.admin.vo.StatSummaryVO;
import com.kangjian.cloud.admin.vo.StatTrendVO;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理端统计:工作台、数据看板。
 *
 * 所有"多行 → 汇总"的活都交给 AdminStatsMapper 在库里做(GROUP BY / SUM / LIMIT),
 * 这里只负责:补零日期序列、把 store_id 翻成门店名、拼响应结构。
 * ★ 不要在这里新增 selectList 全表查询 —— 订单表每涨一个数量级,看板就会卡一次。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminStatsService {

    /** 计入营业额的订单状态:1 已支付待约号 / 2 已预约待体检 / 3 已完成 */
    private static final List<Integer> PAID_STATUS = List.of(1, 2, 3);
    /** 套餐销量榜取前 N 名(排序和截断都在 SQL 里做) */
    private static final int TOP_PACKAGE = 8;
    /** 金额趋势回看月数 */
    private static final int TREND_MONTHS = 6;
    /** 订单趋势回看天数 */
    private static final int TREND_DAYS = 7;

    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM-dd");
    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy-MM");

    private final AdminStatsMapper statsMapper;
    private final AppointmentMapper appointmentMapper;
    private final CustomerMapper customerMapper;
    private final CheckinMapper checkinMapper;
    private final StoreMapper storeMapper;

    /* ==================== 工作台 ==================== */

    public Map<String, Object> dashboard() {
        LocalDate today = LocalDate.now();
        LocalDateTime start = today.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();

        // 今日订单笔数(全状态)与今日营业额(仅已支付态)一条 SQL 出
        StatSummaryVO todaySum = statsMapper.countAndPaidAmount(start, end, PAID_STATUS);
        long todayOrders = todaySum == null ? 0L : nvl(todaySum.getCnt());
        BigDecimal todayAmount = todaySum == null ? BigDecimal.ZERO : nvl(todaySum.getAmt());

        // 今日预约(不含已取消),与今日签到数是两个不同指标,别合并
        long todayAppointments = nvl(appointmentMapper.selectCount(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getExamDate, today)
                .ne(AppointmentEntity::getStatus, 2)));

        long checked = nvl(checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getCheckinDate, today)));

        long inExam = nvl(checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getCheckinDate, today)
                .eq(CheckinEntity::getQueueStatus, 2)));

        // 近 7 日趋势:一条 GROUP BY 取回,再按日期序列补零(没有订单的那天前端要显示 0 而不是断点)
        LocalDate weekStart = today.minusDays(TREND_DAYS - 1);
        Map<String, Long> countByDay = new HashMap<>(TREND_DAYS * 2);
        for (StatTrendVO v : statsMapper.countOrderByDay(weekStart.atStartOfDay(), end)) {
            countByDay.put(v.getLabel(), nvl(v.getCnt()));
        }

        List<String> dates = new ArrayList<>(TREND_DAYS);
        List<Long> trend = new ArrayList<>(TREND_DAYS);
        for (int i = TREND_DAYS - 1; i >= 0; i--) {
            String label = today.minusDays(i).format(MD);
            dates.add(label);
            trend.add(countByDay.getOrDefault(label, 0L));
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("weekDates", dates);
        m.put("weekTrend", trend);
        m.put("todayOrders", todayOrders);
        m.put("todayAmount", todayAmount);
        m.put("todayAppointments", todayAppointments);
        m.put("checkedIn", checked);
        m.put("inExam", inExam);
        return m;
    }

    /* ==================== 数据看板 ==================== */

    public Map<String, Object> overview() {
        StatSummaryVO paid = statsMapper.sumPaidSummary(PAID_STATUS);
        long totalOrders = paid == null ? 0L : nvl(paid.getCnt());
        BigDecimal totalAmount = paid == null ? BigDecimal.ZERO : nvl(paid.getAmt());
        long totalCustomers = nvl(customerMapper.selectCount(null));

        LocalDate today = LocalDate.now();
        long todayAppts = nvl(appointmentMapper.selectCount(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getExamDate, today)
                .ne(AppointmentEntity::getStatus, 2)));
        long todayChecked = nvl(checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getCheckinDate, today)));

        double checkinRate = todayAppts == 0 ? 0D
                : BigDecimal.valueOf(todayChecked * 100.0 / todayAppts)
                .setScale(1, RoundingMode.HALF_UP).doubleValue();

        BigDecimal avg = totalOrders == 0 ? BigDecimal.ZERO
                : totalAmount.divide(BigDecimal.valueOf(totalOrders), 2, RoundingMode.HALF_UP);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalOrders", totalOrders);
        m.put("totalAmount", totalAmount);
        m.put("totalCustomers", totalCustomers);
        m.put("checkinRate", checkinRate);
        m.put("avgOrderAmount", avg);
        return m;
    }

    public Map<String, Object> detail() {
        // 套餐销量:订单明细按套餐名快照聚合(只算已支付订单,与门店榜/金额趋势同口径)
        List<Map<String, Object>> topRank = new ArrayList<>(TOP_PACKAGE);
        for (StatItemVO v : statsMapper.selectPackageRank(PAID_STATUS, TOP_PACKAGE)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("name", v.getName());
            r.put("count", nvl(v.getCnt()));
            r.put("amount", nvl(v.getAmt()));
            topRank.add(r);
        }

        // 门店销售:SQL 只回 store_id,名称在这里补(门店表很小,可以整表读)
        Map<Long, String> storeNames = storeMapper.selectList(null).stream()
                .filter(s -> s.getId() != null && s.getName() != null)
                .collect(Collectors.toMap(StoreEntity::getId, StoreEntity::getName, (a, b) -> a));
        List<Map<String, Object>> storeRank = new ArrayList<>();
        for (StatStoreVO v : statsMapper.selectStoreRank(PAID_STATUS)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("name", storeNames.getOrDefault(v.getStoreId(), "门店" + v.getStoreId()));
            r.put("count", nvl(v.getCnt()));
            r.put("amount", nvl(v.getAmt()));
            storeRank.add(r);
        }

        // 近 6 个月金额趋势:同样 SQL 聚合 + 本地补零,保证没有订单的月份也画在轴上
        LocalDate firstMonth = LocalDate.now().withDayOfMonth(1).minusMonths(TREND_MONTHS - 1);
        List<String> months = new ArrayList<>(TREND_MONTHS);
        Map<String, BigDecimal> monthAmount = new LinkedHashMap<>();
        for (int i = 0; i < TREND_MONTHS; i++) {
            String key = firstMonth.plusMonths(i).format(YM);
            months.add(key);
            monthAmount.put(key, BigDecimal.ZERO);
        }
        for (StatTrendVO v : statsMapper.sumAmountByMonth(PAID_STATUS, firstMonth.atStartOfDay())) {
            if (monthAmount.containsKey(v.getLabel())) {
                monthAmount.put(v.getLabel(), nvl(v.getAmt()));
            }
        }

        Map<String, Object> trend = new LinkedHashMap<>();
        trend.put("months", months);
        trend.put("amounts", months.stream().map(monthAmount::get).toList());

        Map<String, Object> m = new LinkedHashMap<>();
        // 键名必须是 packageRank:Stats.vue 读的是 detail.packageRank,
        // 以前后端返回的是 "rank",两边对不上,套餐销售明细表一直是空的
        m.put("packageRank", topRank);
        m.put("storeRank", storeRank);
        m.put("monthTrend", trend);
        return m;
    }

    /* ==================== 内部 ==================== */

    private static BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static long nvl(Long v) {
        return v == null ? 0L : v;
    }
}
