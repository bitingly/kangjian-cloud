package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.service.AppointmentCreateService;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * domain = appointment → app_appointment(只读)。
 *
 * <p>前端状态只有 待签到 / 已签到 / 已完成 / 已取消 四种,而 appointment.status 只有
 * 0 待体检 / 1 已完成 / 2 已取消 / 3 已改约。「已签到」不是本表的列,
 * 由 app_checkin 里有没有这条预约的签到记录决定,所以状态过滤不能走基类的 eq("status")。
 */
@Component
@RequiredArgsConstructor
public class AdminAppointmentHandler extends AdminCrudHandler<AppointmentEntity> {

    private static final String WAITING = "待签到";
    private static final String CHECKED = "已签到";
    private static final String DONE = "已完成";
    private static final String CANCELED = "已取消";

    private final AppointmentMapper appointmentMapper;
    private final OrderMapper orderMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final CheckinMapper checkinMapper;

    @Override
    public String domain() {
        return "appointment";
    }

    @Override
    protected String label() {
        return "预约";
    }

    @Override
    protected BaseMapper<AppointmentEntity> mapper() {
        return appointmentMapper;
    }

    @Override
    protected AppointmentEntity newEntity() {
        return new AppointmentEntity();
    }

    @Override
    protected Long idOf(AppointmentEntity entity) {
        return entity.getId();
    }

    @Override
    protected boolean readonly() {
        return true;
    }

    @Override
    protected Map<String, Object> toVO(AppointmentEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("apptNo", e.getApptNo());
        r.put("customerName", e.getMemberName());
        r.put("phone", e.getMemberPhone());
        r.put("date", fmt(e.getExamDate()));
        r.put("timeSlot", e.getTimeSlot());
        r.put("orderNo", null);
        r.put("packageName", null);
        r.put("storeName", null);
        r.put("checkinCode", null);
        r.put("queueNo", "");
        r.put("status", statusText(e.getStatus(), false));
        return r;
    }

    /** 订单号 / 套餐名 / 门店名 / 签到码都是别的表,这里按 id 集合批量补齐 */
    @Override
    protected void fillComputed(List<AppointmentEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        Set<Long> orderIds = ids(entities, AppointmentEntity::getOrderId);
        Set<Long> packageIds = ids(entities, AppointmentEntity::getPackageId);
        Set<Long> storeIds = ids(entities, AppointmentEntity::getStoreId);
        Set<Long> apptIds = ids(entities, AppointmentEntity::getId);

        Map<Long, String> orderNo = orderIds.isEmpty() ? Collections.emptyMap()
                : orderMapper.selectBatchIds(orderIds).stream()
                .collect(Collectors.toMap(OrderEntity::getId, OrderEntity::getOrderNo, (a, b) -> a));
        Map<Long, String> packageName = packageIds.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectBatchIds(packageIds).stream()
                .collect(Collectors.toMap(PackageEntity::getId, PackageEntity::getName, (a, b) -> a));
        Map<Long, String> storeName = storeIds.isEmpty() ? Collections.emptyMap()
                : storeMapper.selectBatchIds(storeIds).stream()
                .collect(Collectors.toMap(StoreEntity::getId, StoreEntity::getName, (a, b) -> a));

        Map<Long, String> queueNo = apptIds.isEmpty() ? Collections.emptyMap()
                : checkinMapper.selectList(new QueryWrapper<CheckinEntity>().in("appointment_id", apptIds))
                .stream()
                .collect(Collectors.toMap(CheckinEntity::getAppointmentId, CheckinEntity::getQueueNo, (a, b) -> a));

        for (int i = 0; i < entities.size(); i++) {
            AppointmentEntity e = entities.get(i);
            Map<String, Object> r = rows.get(i);
            r.put("orderNo", orderNo.get(e.getOrderId()));
            r.put("packageName", packageName.get(e.getPackageId()));
            r.put("storeName", storeName.get(e.getStoreId()));
            String q = queueNo.get(e.getId());
            // 签到码统一取预约单号后 6 位,和顾客手机上看到的一致;排队号只在核销后才有
            r.put("checkinCode", AppointmentCreateService.checkinCode(e.getApptNo()));
            r.put("queueNo", q == null ? "" : q);
            r.put("status", statusText(e.getStatus(), q != null));
        }
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, AppointmentEntity entity) {
        // 只读域,不会被调用
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("member_name", "member_phone", "appt_no");
    }

    @Override
    protected Integer statusCode(String chinese) {
        // 状态要联 app_checkin 才能判定,走 applyStatusFilter
        return null;
    }

    @Override
    protected void applyStatusFilter(QueryWrapper<AppointmentEntity> wrapper, String chinese) {
        if (!StringUtils.hasText(chinese)) {
            return;
        }
        switch (chinese.trim()) {
            case WAITING -> {
                wrapper.in("status", 0, 3);
                wrapper.notInSql("id", "SELECT appointment_id FROM app_checkin");
            }
            case CHECKED -> {
                wrapper.in("status", 0, 3);
                wrapper.inSql("id", "SELECT appointment_id FROM app_checkin");
            }
            case DONE -> wrapper.eq("status", 1);
            case CANCELED -> wrapper.eq("status", 2);
            default -> throw new BizException("「状态」不支持的值: " + chinese
                    + "(可选: " + WAITING + " / " + CHECKED + " / " + DONE + " / " + CANCELED + ")");
        }
    }

    /** 日期按 exam_date,门店按名称翻译成 store_id */
    @Override
    protected void applyExtraFilter(QueryWrapper<AppointmentEntity> wrapper, AdminCrudQuery query) {
        if (StringUtils.hasText(query.getDate())) {
            try {
                wrapper.eq("exam_date", LocalDate.parse(query.getDate().trim()));
            } catch (DateTimeParseException e) {
                throw new BizException("「日期」格式不正确: " + query.getDate() + "(示例: 2026-12-02)");
            }
        }
        if (StringUtils.hasText(query.getStoreName())) {
            Long storeId = resolveStoreId(query.getStoreName().trim());
            // 门店名查不到就返回空列表,不要退化成"无条件"
            wrapper.eq("store_id", storeId == null ? -1L : storeId);
        }
    }

    private Long resolveStoreId(String name) {
        StoreEntity store = storeMapper.selectOne(new QueryWrapper<StoreEntity>()
                .eq("name", name).last("LIMIT 1"));
        return store == null ? null : store.getId();
    }

    private static String statusText(Integer status, boolean checked) {
        if (Objects.equals(status, 2)) {
            return CANCELED;
        }
        if (Objects.equals(status, 1)) {
            return DONE;
        }
        return checked ? CHECKED : WAITING;
    }

    private static Set<Long> ids(List<AppointmentEntity> entities, Function<AppointmentEntity, Long> getter) {
        Set<Long> set = new HashSet<>();
        for (AppointmentEntity e : entities) {
            Long id = getter.apply(e);
            if (id != null) {
                set.add(id);
            }
        }
        return set;
    }
}
