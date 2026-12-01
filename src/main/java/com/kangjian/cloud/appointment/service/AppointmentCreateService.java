package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.dto.AppointmentCreateDTO;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.vo.AppointmentVO;
import com.kangjian.cloud.common.exception.BizException;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 约号(体检预约,实名制)。
 *
 * 业务:已支付订单 → 填体检人(姓名+身份证+手机号)+ 日期时段 → 扣号源 → 生成预约单 → 订单 1→2
 *
 * 为什么要实名:
 *   体检中心到店要用身份证核验"来的人就是预约的人",只有签到码不行 —— 谁都能拿着别人的码去
 *
 * 关键点:
 *  ① 只有已支付订单能约;② 幂等按 order_id;③ 号源条件更新防超卖;
 *  ④ 同一体检人同一天同一门店不能重复预约(防重复占号);
 *  ⑤ 身份证只存脱敏值,不存明文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentCreateService {

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /** 身份证校验位权重与对应字符 */
    private static final int[] ID_WEIGHTS = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
    private static final char[] ID_CHECK = {'1', '0', 'X', '9', '8', '7', '6', '5', '4', '3', '2'};

    private final AppointmentMapper appointmentMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ScheduleMapper scheduleMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;

    @Transactional(rollbackFor = Exception.class)
    public AppointmentVO create(AppointmentCreateDTO dto) {
        Long customerId = UserContext.getUserId();

        // ① 查订单(双条件,防越权)
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, dto.getOrderNo())
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }

        // ② 幂等:这单已经约过 → 返回那张预约单
        AppointmentEntity exist = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderId, order.getId())
                .last("limit 1"));
        if (exist != null) {
            log.info("[预约] 幂等命中 orderNo={} apptNo={}", order.getOrderNo(), exist.getApptNo());
            return toVO(exist, order);
        }

        // ③ 状态机
        if (!Integer.valueOf(1).equals(order.getStatus())) {
            throw new BizException("只有已支付的订单可以预约体检");
        }

        // ④ 身份证校验(格式 + 校验位)
        String idCard = dto.getIdCard().trim().toUpperCase();
        if (!validIdCard(idCard)) {
            throw new BizException("身份证号不正确,请核对后重试");
        }
        String idCardMask = maskIdCard(idCard);
        String phone = dto.getPhone().trim();

        // ⑤ 取订单明细第一条(一单一套餐一人)
        List<OrderItemEntity> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItemEntity>()
                .eq(OrderItemEntity::getOrderId, order.getId())
                .orderByAsc(OrderItemEntity::getId)
                .last("limit 1"));
        if (items.isEmpty()) {
            throw new BizException("订单没有体检项目");
        }
        OrderItemEntity item = items.get(0);

        // ⑥ 解析日期 + 找号源
        LocalDate examDate;
        try {
            examDate = LocalDate.parse(dto.getDate().trim());
        } catch (DateTimeParseException e) {
            throw new BizException("体检日期格式不正确");
        }

        // ⑦ ★ 同一体检人同一天同门店不能重复预约(实名制的业务规则)
        Long dup = appointmentMapper.selectCount(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getStoreId, order.getStoreId())
                .eq(AppointmentEntity::getExamDate, examDate)
                .eq(AppointmentEntity::getMemberIdCardMask, idCardMask)
                .in(AppointmentEntity::getStatus, List.of(0, 1)));
        if (dup != null && dup > 0) {
            throw new BizException("该体检人当天在这家门店已有预约,请勿重复预约");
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

        // ⑧ 扣号源
        if (scheduleMapper.book(schedule.getId(), 1) == 0) {
            throw new BizException("该时段已约满,请换一个时段");
        }

        // ⑨ 生成预约单(实名信息:姓名全文 + 身份证脱敏 + 手机号)
        AppointmentEntity appt = new AppointmentEntity();
        appt.setApptNo(nextApptNo());
        appt.setOrderId(order.getId());
        appt.setOrderItemId(item.getId());
        appt.setCustomerId(customerId);
        appt.setMemberName(dto.getMemberName().trim());
        appt.setMemberIdCardMask(idCardMask);
        appt.setMemberPhone(phone);
        appt.setStoreId(order.getStoreId());
        appt.setPackageId(item.getPackageId());
        appt.setScheduleId(schedule.getId());
        appt.setExamDate(examDate);
        appt.setTimeSlot(dto.getTimeSlot());
        appt.setStatus(0);
        appointmentMapper.insert(appt);

        // ⑩ 订单 1 已支付 → 2 已预约
        OrderEntity orderUpdate = new OrderEntity();
        orderUpdate.setId(order.getId());
        orderUpdate.setStatus(2);
        orderMapper.updateById(orderUpdate);

        log.info("[预约] 成功 apptNo={} orderNo={} member={} date={} slot={}",
                appt.getApptNo(), order.getOrderNo(), appt.getMemberName(), examDate, dto.getTimeSlot());
        return toVO(appt, order);
    }

    /** 身份证校验:18 位 + 末位校验码 */
    static boolean validIdCard(String s) {
        if (s == null || !s.matches("^\\d{17}[\\dX]$")) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < 17; i++) {
            sum += (s.charAt(i) - '0') * ID_WEIGHTS[i];
        }
        return ID_CHECK[sum % 11] == s.charAt(17);
    }

    /** 身份证脱敏:前 3 + *** + 后 4 */
    static String maskIdCard(String s) {
        if (s == null || s.length() < 8) {
            return s;
        }
        return s.substring(0, 3) + "***" + s.substring(s.length() - 4);
    }

    /** 手机号脱敏 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private String nextApptNo() {
        return "AP" + LocalDateTime.now().format(NO_FMT)
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

    static String checkinCode(String apptNo) {
        if (apptNo == null || apptNo.length() < 6) {
            return apptNo;
        }
        return apptNo.substring(apptNo.length() - 6);
    }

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
                .memberIdCard(a.getMemberIdCardMask())
                .memberPhone(maskPhone(a.getMemberPhone()))
                .status(a.getStatus())
                .statusText(statusText(a.getStatus()))
                .createTime(a.getCreateTime())
                .build();
    }
}