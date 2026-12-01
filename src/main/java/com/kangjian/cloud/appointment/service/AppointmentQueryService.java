package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.vo.AppointmentVO;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.service.CheckinService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 我的预约查询。所有查询都带 customer_id,防越权。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentQueryService {

    private final AppointmentMapper appointmentMapper;
    private final OrderMapper orderMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final CheckinService checkinService;

    /** 我的预约列表(可按状态中文/数字过滤) */
    public List<AppointmentVO> list(String statusParam) {
        Long customerId = UserContext.getUserId();

        LambdaQueryWrapper<AppointmentEntity> wrapper = new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getCustomerId, customerId)
                .orderByDesc(AppointmentEntity::getId);

        Integer status = parseStatus(statusParam);
        if (status != null) {
            // 显式按状态筛(比如 ?status=已取消)
            wrapper.eq(AppointmentEntity::getStatus, status);
        } else {
            // ★ 默认不显示已取消(2):用户取消了就不该再出现在"我的预约"里
            wrapper.ne(AppointmentEntity::getStatus, 2);
        }

        List<AppointmentEntity> list = appointmentMapper.selectList(wrapper);
        if (list.isEmpty()) {
            return Collections.emptyList();
        }

        // 批量查套餐名 / 门店名 / 订单号 / 签到记录,避免 N+1
        // ★ P1-5:签到记录原来是在 buildVO 里一条一条查的(20 条预约 = 20 次 selectOne),
        //   现在和上面三个一样先 in(...) 批量查完,再按 appointmentId 做成 Map
        Map<Long, CheckinEntity> checkins = checkinService.mapByAppointmentIds(
                list.stream().map(AppointmentEntity::getId).toList());

        Set<Long> packageIds = list.stream().map(AppointmentEntity::getPackageId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> packageNames = packageIds.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectBatchIds(packageIds).stream()
                        .collect(Collectors.toMap(PackageEntity::getId, PackageEntity::getName));

        Set<Long> storeIds = list.stream().map(AppointmentEntity::getStoreId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> storeNames = storeIds.isEmpty() ? Collections.emptyMap()
                : storeMapper.selectBatchIds(storeIds).stream()
                        .collect(Collectors.toMap(StoreEntity::getId, StoreEntity::getName));

        Set<Long> orderIds = list.stream().map(AppointmentEntity::getOrderId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> orderNos = orderIds.isEmpty() ? Collections.emptyMap()
                : orderMapper.selectBatchIds(orderIds).stream()
                        .collect(Collectors.toMap(OrderEntity::getId, OrderEntity::getOrderNo));

        return list.stream()
                .map(a -> buildVO(a, packageNames.get(a.getPackageId()),
                        storeNames.get(a.getStoreId()), orderNos.get(a.getOrderId()),
                        checkins.get(a.getId())))
                .toList();
    }

    /** 预约详情(★ id + customer_id 双条件) */
    public AppointmentVO detail(Long id) {
        Long customerId = UserContext.getUserId();
        AppointmentEntity a = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, id)
                .eq(AppointmentEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (a == null) {
            throw new BizException("预约不存在");
        }
        PackageEntity pkg = a.getPackageId() == null ? null : packageMapper.selectById(a.getPackageId());
        StoreEntity store = a.getStoreId() == null ? null : storeMapper.selectById(a.getStoreId());
        OrderEntity order = a.getOrderId() == null ? null : orderMapper.selectById(a.getOrderId());
        return buildVO(a, pkg == null ? null : pkg.getName(),
                store == null ? null : store.getName(), order == null ? null : order.getOrderNo(),
                checkinService.findByAppointmentId(a.getId()));
    }

    private AppointmentVO buildVO(AppointmentEntity a, String packageName,
                                         String storeName, String orderNo, CheckinEntity checkin) {
        return AppointmentVO.builder()
                .id(a.getId())
                .apptNo(a.getApptNo())
                .checkinCode(AppointmentCreateService.checkinCode(a.getApptNo()))
                .orderNo(orderNo)
                .examDate(a.getExamDate())
                .timeSlot(a.getTimeSlot())
                .storeName(storeName)
                .packageName(packageName)
                // ★ 详情页改约时要拿 packageId/storeId 去查号源,漏了这两个字段
                //   前端 loadSlots() 里的 if (!packageId) return 会永远提前返回 → 时段下拉永远空
                .packageId(a.getPackageId())
                .storeId(a.getStoreId())
                .memberName(a.getMemberName())
                .memberPhone(AppointmentCreateService.maskPhone(a.getMemberPhone()))
                .memberIdCard(a.getMemberIdCardMask())
                .checkedIn(checkin != null)
                .queueNo(checkin == null ? null : checkin.getQueueNo())
                .status(a.getStatus())
                .statusText(AppointmentCreateService.statusText(a.getStatus()))
                .createTime(a.getCreateTime())
                .build();
    }

    /** 前端可能传中文也可能传数字 */
    private static Integer parseStatus(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String s = raw.trim();
        switch (s) {
            case "待体检": return 0;
            case "已完成": return 1;
            case "已取消": return 2;
            case "已改约": return 3;
            default:
                try {
                    return Integer.parseInt(s);
                } catch (NumberFormatException e) {
                    return null;
                }
        }
    }
}