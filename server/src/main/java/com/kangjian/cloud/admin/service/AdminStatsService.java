package com.kangjian.cloud.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理端统计:工作台、数据看板。
 * 数据量小,统一用单表查询 + 内存聚合,避免手写复杂 SQL。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminStatsService {

    /** 计入营业额的订单状态:1 已支付待约号 / 2 已预约待体检 / 3 已完成 */
    private static final List<Integer> PAID_STATUS = List.of(1, 2, 3);
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM-dd");
    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy-MM");

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final AppointmentMapper appointmentMapper;
    private final CustomerMapper customerMapper;
    private final CheckinMapper checkinMapper;
    private final StoreMapper storeMapper;

    /* ==================== 工作台 ==================== */

    public Map<String, Object> dashboard() {
        LocalDate today = LocalDate.now();
        LocalDateTime start = today.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();

        List<OrderEntity> todayOrders = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .ge(OrderEntity::getCreateTime, start)
                .lt(OrderEntity::getCreateTime, end));

        BigDecimal todayAmount = todayOrders.stream()
                .filter(o -> o.getStatus() != null && PAID_STATUS.contains(o.getStatus()))
                .map(o -> nvl(o.getPayAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long checkedIn = nvl(appointmentMapper.selectCount(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getExamDate, today)
                .ne(AppointmentEntity::getStatus, 2)));

        long todayAppointments = checkedIn;

        long checked = nvl(checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getCheckinDate, today)));

        long inExam = nvl(checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getCheckinDate, today)
                .eq(CheckinEntity::getQueueStatus, 2)));

        // 近 7 日趋势按【订单创建时间】计数,口径和 todayOrders 一致;
        // 之前按 exam_date 数预约,会出现"今日订单 6、柱子 0"的对不上
        List<String> dates = new ArrayList<>(7);
        List<Long> trend = new ArrayList<>(7);
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            dates.add(d.format(MD));
            trend.add(nvl(orderMapper.selectCount(new LambdaQueryWrapper<OrderEntity>()
                    .ge(OrderEntity::getCreateTime, d.atStartOfDay())
                    .lt(OrderEntity::getCreateTime, d.plusDays(1).atStartOfDay()))));
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("weekDates", dates);
        m.put("weekTrend", trend);
        m.put("todayOrders", (long) todayOrders.size());
        m.put("todayAmount", todayAmount);
        m.put("todayAppointments", todayAppointments);
        m.put("checkedIn", checked);
        m.put("inExam", inExam);
        return m;
    }

    /* ==================== 数据看板 ==================== */

    public Map<String, Object> overview() {
        List<OrderEntity> paid = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .in(OrderEntity::getStatus, PAID_STATUS));

        BigDecimal totalAmount = paid.stream()
                .map(o -> nvl(o.getPayAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long totalOrders = paid.size();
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
        // 套餐销量:订单明细按套餐名聚合(名称是下单时的快照)
        List<OrderItemEntity> items = orderItemMapper.selectList(null);
        Map<String, List<OrderItemEntity>> byPkg = items.stream()
                .filter(i -> i.getPackageName() != null)
                .collect(Collectors.groupingBy(OrderItemEntity::getPackageName));

        List<Map<String, Object>> rank = new ArrayList<>();
        byPkg.forEach((name, list) -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("name", name);
            r.put("count", list.size());
            r.put("amount", list.stream().map(i -> nvl(i.getSubPrice())).reduce(BigDecimal.ZERO, BigDecimal::add));
            rank.add(r);
        });
        rank.sort(Comparator.comparing((Map<String, Object> r) -> (BigDecimal) r.get("amount")).reversed());
        List<Map<String, Object>> topRank = rank.stream().limit(8).toList();

        // 门店销售:已支付订单按门店聚合
        List<OrderEntity> paid = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .in(OrderEntity::getStatus, PAID_STATUS));
        Map<Long, StoreEntity> stores = storeMapper.selectList(null).stream()
                .collect(Collectors.toMap(StoreEntity::getId, s -> s, (a, b) -> a));
        Map<Long, List<OrderEntity>> byStore = paid.stream()
                .filter(o -> o.getStoreId() != null)
                .collect(Collectors.groupingBy(OrderEntity::getStoreId));

        List<Map<String, Object>> storeRank = new ArrayList<>();
        byStore.forEach((sid, list) -> {
            StoreEntity s = stores.get(sid);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("name", s == null ? "门店" + sid : s.getName());
            r.put("count", list.size());
            r.put("amount", list.stream().map(o -> nvl(o.getPayAmount())).reduce(BigDecimal.ZERO, BigDecimal::add));
            storeRank.add(r);
        });
        storeRank.sort(Comparator.comparing((Map<String, Object> r) -> (BigDecimal) r.get("amount")).reversed());

        // 近 6 个月金额趋势
        LocalDate firstMonth = LocalDate.now().withDayOfMonth(1).minusMonths(5);
        List<OrderEntity> recent = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .in(OrderEntity::getStatus, PAID_STATUS)
                .ge(OrderEntity::getCreateTime, firstMonth.atStartOfDay()));

        Map<String, BigDecimal> monthAmount = new LinkedHashMap<>();
        List<String> months = new ArrayList<>(6);
        for (int i = 0; i < 6; i++) {
            String key = firstMonth.plusMonths(i).format(YM);
            months.add(key);
            monthAmount.put(key, BigDecimal.ZERO);
        }
        for (OrderEntity o : recent) {
            if (o.getCreateTime() == null) {
                continue;
            }
            String key = o.getCreateTime().format(YM);
            if (monthAmount.containsKey(key)) {
                monthAmount.put(key, monthAmount.get(key).add(nvl(o.getPayAmount())));
            }
        }

        Map<String, Object> trend = new LinkedHashMap<>();
        trend.put("months", months);
        trend.put("amounts", months.stream().map(monthAmount::get).toList());

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rank", topRank);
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
