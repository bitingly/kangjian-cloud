package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 取消【预约】(注意:不是取消订单)。
 *
 * 设计要点:取消预约 ≠ 订单作废
 *   预约单变成"已取消"、号源归还,但【订单保留】并回到 status=1(已支付待约号)。
 *   用户接下来有两个选择:
 *     ① 重新预约(订单页「去约号」换时间)✓
 *     ② 不体检了 → 去订单页「取消订单」→ 走退款 ✓
 *   这样用户不会因为临时改计划就把已付的钱退掉(体检卡/报销都需要订单在)✓
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentCancelService {

    private final AppointmentMapper appointmentMapper;
    private final OrderMapper orderMapper;
    private final ScheduleStockService scheduleStockService;

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long appointmentId, String reason) {
        Long customerId = UserContext.getUserId();

        AppointmentEntity appt = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, appointmentId)
                .eq(AppointmentEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (appt == null) {
            throw new BizException("预约不存在");
        }
        // 改约后 status=3,取消也必须放行(3 仍然是没体检的有效预约)
        if (!Integer.valueOf(0).equals(appt.getStatus()) && !Integer.valueOf(3).equals(appt.getStatus())) {
            throw new BizException("该预约当前状态不可取消(已取消/已完成)");
        }

        // ① 预约单 → 已取消
        AppointmentEntity apptUpdate = new AppointmentEntity();
        apptUpdate.setStatus(2);
        apptUpdate.setCancelReason(reason == null || reason.isBlank() ? "用户取消预约" : reason.trim());
        if (appointmentMapper.updateIfUnchanged(appt, apptUpdate) == 0) {
            throw new BizException("预约已变更,请刷新后重试");
        }

        // ② 号源归还:库加成功,事务提交后才回补 Redis
        if (appt.getScheduleId() != null) {
            scheduleStockService.release(appt.getScheduleId(), 1);
            log.info("[预约] 取消并归还号源 scheduleId={}", appt.getScheduleId());
        }

        // ③ 订单保留!但只有当这笔订单【再没有别的有效预约】时才回到 1(已支付待约号)。
        //    一单多套餐时可能还有另一条明细的预约在,那时订单必须留在 2 ——
        //    无条件置 1 会让用户看到"未预约",而实际上还有一次体检没做。
        if (appt.getOrderId() != null) {
            Long others = appointmentMapper.selectCount(new LambdaQueryWrapper<AppointmentEntity>()
                    .eq(AppointmentEntity::getOrderId, appt.getOrderId())
                    .in(AppointmentEntity::getStatus, AppointmentDuplicateChecker.ACTIVE_STATUS)
                    .ne(AppointmentEntity::getId, appt.getId()));
            if (others != null && others > 0) {
                log.info("[预约] 取消成功,订单仍有 {} 张有效预约,保持「已预约」 orderId={}", others, appt.getOrderId());
                return;
            }
            OrderEntity orderUpdate = new OrderEntity();
            orderUpdate.setId(appt.getOrderId());
            orderUpdate.setStatus(1);
            orderMapper.updateById(orderUpdate);
            log.info("[预约] 取消成功,订单回到「已支付待约号」 orderId={}", appt.getOrderId());
        }
    }
}
