package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.dto.AppointmentCreateDTO;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.vo.AppointmentVO;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 约号(体检预约)。
 *
 * 业务流程:已支付订单 → 选日期+时段 → 扣号源 → 生成预约单 → 订单状态 1(已支付) 变 2(已预约)
 *
 * 关键点:
 *  ① 只有【已支付】的订单能约号(status=1);
 *  ② 幂等按 order_id 查:一单只能约一次(uk_appt_order_item 是并发层的兜底);
 *  ③ 号源用条件更新扣减(book),余量不够就回滚 —— 不会超卖;
 *  ④ 预约单、订单状态、号源扣减在【同一个事务】里,要么全成要么全不成。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentCreateService {

    /** 预约单号里的时间部分格式 */
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AppointmentMapper appointmentMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ScheduleMapper scheduleMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final CustomerMapper customerMapper;

    @Transactional(rollbackFor = Exception.class)
    public AppointmentVO create(AppointmentCreateDTO dto) {
        Long customerId = UserContext.getUserId();

        // ① 查订单(★ 双条件:订单号 + 归属,只按订单号查会越权)
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, dto.getOrderNo())
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }

        // ② 幂等:这笔订单已经约过 → 直接返回那张预约单
        AppointmentEntity exist = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderId, order.getId())
                .last("limit 1"));
        if (exist != null) {
            log.info("[预约] 幂等命中 orderNo={} apptNo={}", order.getOrderNo(), exist.getApptNo());
            return toVO(exist, order);
        }

        // ③ 状态机:只有"已支付待约号"(1)能约
        if (!Integer.valueOf(1).equals(order.getStatus())) {
            throw new BizException("只有已支付的订单可以预约体检");
        }

        // ④ 取订单明细第一条(预约按第一个套餐算)
        List<OrderItemEntity> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItemEntity>()
                .eq(OrderItemEntity::getOrderId, order.getId())
                .orderByAsc(OrderItemEntity::getId)
                .last("limit 1"));
        if (items.isEmpty()) {
            throw new BizException("订单没有体检项目");
        }
        OrderItemEntity item = items.get(0);

        // ⑤ 解析日期 + 找号源(5 个条件缺一不可)
        LocalDate examDate;
        try {
            examDate = LocalDate.parse(dto.getDate().trim());
        } catch (DateTimeParseException e) {
            throw new BizException("体检日期格式不正确");
        }

        ScheduleEntity schedule = scheduleMapper.selectOne(new LambdaQueryWrapper<ScheduleEntity>()
                .eq(ScheduleEntity::getPackageId, item.getPackageId())
                .eq(ScheduleEntity::getStoreId, order.getStoreId())
                .eq(ScheduleEntity::getExamDate, examDate)
                .eq(ScheduleEntity::getTimeSlot, dto.getTimeSlot())
                .eq(ScheduleEntity::getStatus, 1)
                .last("limit 1"));
        if (schedule == null) {
            throw new BizException("该日期时段不可预约,请换一个");
        }

        // ⑥ ★ 扣号源:条件更新,返回 0 说明余量不够 → 抛异常让事务回滚
        if (scheduleMapper.book(schedule.getId(), 1) == 0) {
            throw new BizException("该时段已约满,请换一个时段");
        }

        // ⑦ 生成预约单
        CustomerEntity customer = customerMapper.selectById(customerId);
        AppointmentEntity appt = new AppointmentEntity();
        appt.setApptNo(nextApptNo());
        appt.setOrderId(order.getId());
        appt.setOrderItemId(item.getId());
        appt.setCustomerId(customerId);
        appt.setMemberName(StringUtils.hasText(dto.getMemberName())
                ? dto.getMemberName().trim() : defaultMemberName(customer));
        appt.setStoreId(order.getStoreId());
        appt.setPackageId(item.getPackageId());
        appt.setScheduleId(schedule.getId());
        appt.setExamDate(examDate);
        appt.setTimeSlot(dto.getTimeSlot());
        appt.setStatus(0);                 // 0 待体检
        appointmentMapper.insert(appt);

        // ⑧ 订单状态 1 已支付 → 2 已预约(只 set 要改的字段)
        OrderEntity orderUpdate = new OrderEntity();
        orderUpdate.setId(order.getId());
        orderUpdate.setStatus(2);
        orderMapper.updateById(orderUpdate);

        log.info("[预约] 成功 apptNo={} orderNo={} date={} slot={} scheduleId={}",
                appt.getApptNo(), order.getOrderNo(), examDate, dto.getTimeSlot(), schedule.getId());
        return toVO(appt, order);
    }

    /** 体检人姓名:没传就用客户真名 → 昵称 → 兜底"体检人" */
    private String defaultMemberName(CustomerEntity c) {
        if (c == null) {
            return "体检人";
        }
        if (StringUtils.hasText(c.getRealName())) {
            return c.getRealName();
        }
        if (StringUtils.hasText(c.getNickname())) {
            return c.getNickname();
        }
        return "体检人";
    }

    /** 预约单号:AP + 年月日时分秒 + 3 位随机 */
    private String nextApptNo() {
        return "AP" + LocalDateTime.now().format(NO_FMT)
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

    /** 签到码:预约单号后 6 位(表里没有这个字段) */
    static String checkinCode(String apptNo) {
        if (apptNo == null || apptNo.length() < 6) {
            return apptNo;
        }
        return apptNo.substring(apptNo.length() - 6);
    }

    /** 状态码 → 中文 */
    static String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case 0 -> "待体检";
            case 1 -> "已完成";
            case 2 -> "已取消";
            case 3 -> "已改约";
            default -> "未知";
        };
    }

    private AppointmentVO toVO(AppointmentEntity a, OrderEntity o) {
        PackageEntity pkg = a.getPackageId() == null ? null : packageMapper.selectById(a.getPackageId());
        StoreEntity store = a.getStoreId() == null ? null : storeMapper.selectById(a.getStoreId());
        return AppointmentVO.builder()
                .id(a.getId())
                .apptNo(a.getApptNo())
                .checkinCode(checkinCode(a.getApptNo()))
                .orderNo(o == null ? null : o.getOrderNo())
                .examDate(a.getExamDate())
                .timeSlot(a.getTimeSlot())
                .storeName(store == null ? null : store.getName())
                .packageName(pkg == null ? null : pkg.getName())
                .memberName(a.getMemberName())
                .status(a.getStatus())
                .statusText(statusText(a.getStatus()))
                .createTime(a.getCreateTime())
                .build();
    }
}