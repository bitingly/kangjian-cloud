package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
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
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * domain = schedule → pms_schedule(号源)。
 *
 * <p>前端表单传的是门店名、套餐名,库里存的是 store_id / package_id,写入时翻译;
 * 唯一索引 uk_schedule_store_pkg_date_slot 保证同一门店×套餐×日期×时段只有一行,
 * 重复放号前先查一次给出可读提示,不要等 SQL 抛 DuplicateKey。
 */
@Component
@RequiredArgsConstructor
public class AdminScheduleHandler extends AdminCrudHandler<ScheduleEntity> {

    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final ScheduleMapper scheduleMapper;
    private final StoreMapper storeMapper;
    private final PackageMapper packageMapper;
    /** 管理端改容量 / 停诊 / 删除后,Redis 里的余量必须失效,否则用户还能按旧余量预约 */
    private final ScheduleStockService scheduleStockService;
    /** 删除 / 调容量前的实际预约数校验 */
    private final AdminReferenceMapper referenceMapper;

    @Override
    public String domain() {
        return "schedule";
    }

    @Override
    protected String label() {
        return "号源";
    }

    @Override
    protected BaseMapper<ScheduleEntity> mapper() {
        return scheduleMapper;
    }

    @Override
    protected ScheduleEntity newEntity() {
        return new ScheduleEntity();
    }

    @Override
    protected Long idOf(ScheduleEntity entity) {
        return entity.getId();
    }

    @Override
    protected Map<String, Object> toVO(ScheduleEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("storeName", null);
        r.put("packageName", null);
        r.put("date", fmt(e.getExamDate()));
        r.put("timeSlot", e.getTimeSlot());
        r.put("booked", e.getBooked());
        r.put("capacity", e.getCapacity());
        r.put("status", labelOf(STATUS_TEXT, e.getStatus()));
        return r;
    }

    @Override
    protected void fillComputed(List<ScheduleEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        Set<Long> storeIds = ids(entities, ScheduleEntity::getStoreId);
        Set<Long> packageIds = ids(entities, ScheduleEntity::getPackageId);

        Map<Long, String> storeNames = storeIds.isEmpty() ? Collections.emptyMap()
                : storeMapper.selectBatchIds(storeIds).stream()
                .collect(Collectors.toMap(StoreEntity::getId, StoreEntity::getName, (a, b) -> a));
        Map<Long, String> packageNames = packageIds.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectBatchIds(packageIds).stream()
                .collect(Collectors.toMap(PackageEntity::getId, PackageEntity::getName, (a, b) -> a));

        for (int i = 0; i < entities.size(); i++) {
            ScheduleEntity e = entities.get(i);
            Map<String, Object> r = rows.get(i);
            r.put("storeName", storeNames.get(e.getStoreId()));
            r.put("packageName", packageNames.get(e.getPackageId()));
        }
    }

    @Override
    protected void applyDefaults(ScheduleEntity entity) {
        entity.setBooked(0);
        entity.setStatus(1);
    }

    @Override
    protected void afterInsert(ScheduleEntity entity, Map<String, Object> dto) {
        // 新放的号:提交后删一次(其实还不存在),保证下一次读排期按新容量重建
        scheduleStockService.evictAfterCommit(entity.getId());
    }

    @Override
    protected void afterUpdate(ScheduleEntity entity, Map<String, Object> dto) {
        // 改容量 / 改状态(停诊)都会让 Redis 里的余量作废
        scheduleStockService.evictAfterCommit(entity.getId());
    }

    @Override
    protected void afterDelete(ScheduleEntity entity) {
        scheduleStockService.evictAfterCommit(entity.getId());
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, ScheduleEntity entity) {
        String storeName = text(dto, "storeName");
        if (storeName != null) {
            entity.setStoreId(requireStoreId(storeName));
        }
        String packageName = text(dto, "packageName");
        if (packageName != null) {
            entity.setPackageId(requirePackageId(packageName));
        }
        LocalDate date = dateOf(dto, "date");
        if (date != null) {
            entity.setExamDate(date);
        }
        String timeSlot = text(dto, "timeSlot");
        if (timeSlot != null) {
            entity.setTimeSlot(timeSlot);
        }
        Integer capacity = intOf(dto, "capacity");
        if (capacity != null) {
            entity.setCapacity(capacity);
        }
        // booked 绝不从 DTO 收:它是「已经约出去多少」的计数,只能由扣号(book +1)/
        // 还号(release -1)维护。收前端传值意味着运营把 booked 改成 0 就能凭空造出
        // capacity - 0 个可约号 —— 号源直接超卖,而且 booked 一旦和实际预约数对不上,
        // 后面所有「是否约满」的判断都不可信。
        String status = text(dto, "status");
        if (StringUtils.hasText(status)) {
            entity.setStatus(codeOf(STATUS, status, "状态"));
        }
    }

    @Override
    protected void beforeInsert(ScheduleEntity entity, Map<String, Object> dto) {
        if (entity.getStoreId() == null || entity.getPackageId() == null
                || entity.getExamDate() == null || !StringUtils.hasText(entity.getTimeSlot())) {
            throw new BizException("放号需要门店、套餐、日期、时段都填写完整");
        }
        if (entity.getCapacity() == null || entity.getCapacity() < 1) {
            throw new BizException("容量必须大于 0");
        }
        Long exists = scheduleMapper.selectCount(new QueryWrapper<ScheduleEntity>()
                .eq("store_id", entity.getStoreId())
                .eq("package_id", entity.getPackageId())
                .eq("exam_date", entity.getExamDate())
                .eq("time_slot", entity.getTimeSlot()));
        if (exists != null && exists > 0) {
            throw new BizException("该门店 / 套餐 / 日期 / 时段已有号源,请直接调整容量");
        }
    }

    /**
     * 修改前:容量不能小于「已经约出去的人数」。
     *
     * <p><b>为什么不能只信 {@code booked}:</b>它是靠「扣号 +1 / 还号 -1」维护的计数,
     * 历史上只要出现过一次「扣了号但事务回滚没补回来」或种子数据不准,它就会和实际预约数
     * 对不上(线上库里已经能查到 booked=10 而实际有效预约只有 2 的行)。
     * 调小容量真正不能破坏的是「已经约出去的人」,所以底线取 booked 与实际有效预约数里
     * 大的那个 —— 宁可少放号,也不能把已约的人挤掉。
     */
    @Override
    protected void beforeUpdate(ScheduleEntity entity, Map<String, Object> dto) {
        Integer booked = entity.getBooked() == null ? 0 : entity.getBooked();
        Integer capacity = entity.getCapacity() == null ? 0 : entity.getCapacity();
        long active = referenceMapper.countActiveAppointmentsBySchedule(entity.getId());
        long floor = Math.max(booked, active);
        if (capacity < floor) {
            throw new BizException("容量不能小于已预约数(" + floor + ")");
        }
    }

    /**
     * 删除前:号源下还有有效预约就拒绝。
     *
     * <p>号源是物理删除(表无 deleted 列),删掉之后预约单上的 {@code schedule_id} 就指向空,
     * 用户到店核验、还号、取消预约这几条链路全都查不到它。历史预约请改用「停诊」(status = 0)。
     */
    @Override
    protected void beforeDelete(ScheduleEntity entity) {
        long active = referenceMapper.countActiveAppointmentsBySchedule(entity.getId());
        if (active > 0) {
            throw new BizException("该号源已有 " + active + " 人预约,不能删除;请改为「停用」");
        }
    }

    @Override
    protected List<String> keywordColumns() {
        // 号源表没有可搜的文本列,页面只按日期和门店筛
        return List.of();
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyExtraFilter(QueryWrapper<ScheduleEntity> wrapper, AdminCrudQuery query) {
        if (StringUtils.hasText(query.getDate())) {
            try {
                wrapper.eq("exam_date", LocalDate.parse(query.getDate().trim()));
            } catch (DateTimeParseException e) {
                throw new BizException("「日期」格式不正确: " + query.getDate() + "(示例: 2026-12-02)");
            }
        }
        if (StringUtils.hasText(query.getStoreName())) {
            Long storeId = resolveStoreId(query.getStoreName().trim());
            wrapper.eq("store_id", storeId == null ? -1L : storeId);
        }
    }

    @Override
    protected void applyOrder(QueryWrapper<ScheduleEntity> wrapper) {
        wrapper.orderByAsc("exam_date").orderByAsc("time_slot").orderByAsc("id");
    }

    private Long requireStoreId(String name) {
        StoreEntity store = resolveStore(name);
        if (store == null) {
            throw new BizException("门店不存在: " + name);
        }
        return store.getId();
    }

    private Long requirePackageId(String name) {
        PackageEntity pkg = packageMapper.selectOne(new QueryWrapper<PackageEntity>()
                .eq("name", name).last("LIMIT 1"));
        if (pkg == null) {
            throw new BizException("套餐不存在: " + name);
        }
        return pkg.getId();
    }

    private Long resolveStoreId(String name) {
        StoreEntity store = resolveStore(name);
        return store == null ? null : store.getId();
    }

    private StoreEntity resolveStore(String name) {
        return storeMapper.selectOne(new QueryWrapper<StoreEntity>()
                .eq("name", name).last("LIMIT 1"));
    }

    private static Set<Long> ids(List<ScheduleEntity> entities, Function<ScheduleEntity, Long> getter) {
        Set<Long> set = new HashSet<>();
        for (ScheduleEntity e : entities) {
            Long id = getter.apply(e);
            if (id != null) {
                set.add(id);
            }
        }
        return set;
    }
}
