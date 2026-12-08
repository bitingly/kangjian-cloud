package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.DeptEntity;
import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * domain = store → pms_store(门店)。
 * 前端列:id / name / address / phone / deptName / capacity / status
 *
 * <p>门店和部门是一对一的(pms_store.dept_id NOT NULL + uk_store_dept):
 * 前端表单里没有 deptId,只有只读的 deptName。所以
 * <ul>
 *   <li>新增:自动建一个同名的 STORE 部门并挂上(否则 dept_id 为空插不进去);</li>
 *   <li>修改:门店改名时同步部门名,保证列表里 deptName 与门店名一致。</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class StoreAdminHandler extends AdminCrudHandler<StoreEntity> {

    /** pms_store.status:1 营业(启用) / 0 停业(停用) */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final StoreMapper storeMapper;
    private final DeptMapper deptMapper;
    private final AdminLookupService lookup;
    /** 删除前的跨表引用校验 + 删除后的级联清理 */
    private final AdminReferenceMapper referenceMapper;
    /** 级联删号源后必须失效 Redis 余量 */
    private final ScheduleStockService scheduleStockService;

    @Override
    public String domain() {
        return "store";
    }

    @Override
    protected String label() {
        return "门店";
    }

    @Override
    protected BaseMapper<StoreEntity> mapper() {
        return storeMapper;
    }

    @Override
    protected StoreEntity newEntity() {
        return new StoreEntity();
    }

    @Override
    protected Long idOf(StoreEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:门店名称 / 地址
        return List.of("name", "address", "phone");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(StoreEntity entity) {
        entity.setCapacity(50);     // 与 V16 的列默认值保持一致
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(StoreEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("name", entity.getName());
        row.put("address", entity.getAddress());
        row.put("phone", entity.getPhone());
        row.put("deptName", null);  // fillComputed 里补
        row.put("capacity", entity.getCapacity());
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, StoreEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            if (!StringUtils.hasText(name)) {
                throw new BizException("门店名称不能为空");
            }
            entity.setName(name);
        }
        String address = text(dto, "address");
        if (address != null) {
            entity.setAddress(address);
        }
        String phone = text(dto, "phone");
        if (phone != null) {
            entity.setPhone(phone);
        }
        Integer capacity = intOf(dto, "capacity");
        if (capacity != null) {
            entity.setCapacity(capacity);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // deptId / businessHours / 经纬度不在表单里 → 不收
    }

    @Override
    protected void beforeInsert(StoreEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("门店名称不能为空");
        }
        if (entity.getCapacity() == null) {
            entity.setCapacity(50);
        }
        // 门店必须挂在某个部门上(dept_id NOT NULL),前端没给就自动建一个同名 STORE 部门
        if (entity.getDeptId() == null) {
            DeptEntity dept = new DeptEntity();
            dept.setParentId(0L);
            dept.setAncestors("0");
            dept.setName(entity.getName());
            dept.setType("STORE");
            dept.setSort(0);
            dept.setStatus(entity.getStatus() == null ? 1 : entity.getStatus());
            deptMapper.insert(dept);
            entity.setDeptId(dept.getId());
        }
    }

    @Override
    protected void beforeUpdate(StoreEntity entity, Map<String, Object> dto) {
        // 改名同步到对应部门,避免门店名和"所属部门"对不上
        if (entity.getDeptId() == null || !StringUtils.hasText(entity.getName())) {
            return;
        }
        DeptEntity dept = deptMapper.selectById(entity.getDeptId());
        if (dept == null || entity.getName().equals(dept.getName())) {
            return;
        }
        dept.setName(entity.getName());
        deptMapper.updateById(dept);
    }

    /**
     * 删除前:被历史业务数据引用就拒绝。
     *
     * <p>门店是订单 / 预约 / 签到 / 排队的引用对象,删掉之后这些历史记录的 {@code store_id}
     * 就指向空:订单详情显示不出门店、预约单查不到门店名、到店核验记录失去归属。
     * 正确做法是「停业」(status = 0),历史数据照常可查。
     *
     * <p>号源 / 购物车 / 套餐关联是跟着门店走的配置,删除时级联清掉(见 {@link #afterDelete})。
     */
    @Override
    protected void beforeDelete(StoreEntity entity) {
        Long storeId = entity.getId();
        long orders = referenceMapper.countOrdersByStore(storeId);
        if (orders > 0) {
            throw new BizException("该门店已有 " + orders + " 笔订单,不能删除;请改为「停用」");
        }
        long appointments = referenceMapper.countAppointmentsByStore(storeId);
        if (appointments > 0) {
            throw new BizException("该门店已有 " + appointments + " 张预约记录,不能删除;请改为「停用」");
        }
        long checkins = referenceMapper.countCheckinsByStore(storeId);
        if (checkins > 0) {
            throw new BizException("该门店已有 " + checkins + " 条到店签到记录,不能删除;请改为「停用」");
        }
        long queues = referenceMapper.countQueuesByStore(storeId);
        if (queues > 0) {
            throw new BizException("该门店已有 " + queues + " 条排队记录,不能删除;请改为「停用」");
        }
    }

    /**
     * 删除后:级联清掉只属于这个门店的配置数据。
     *
     * <p>号源先取 id 再删 —— Redis 余量要按 id 逐个失效,不失效的话用户还能按旧余量
     * 约到一个已经不存在的门店的号。
     *
     * <p>自动建出来的同名 STORE 部门不删:部门树是权限与员工归属的基础数据,
     * 一个门店被删不代表这个组织节点就该消失,而且部门可能被员工 / 角色引用着。
     */
    @Override
    protected void afterDelete(StoreEntity entity) {
        Long storeId = entity.getId();
        List<Long> scheduleIds = referenceMapper.selectScheduleIdsByStore(storeId);
        referenceMapper.deleteSchedulesByStore(storeId);
        for (Long scheduleId : scheduleIds == null ? List.<Long>of() : scheduleIds) {
            scheduleStockService.evictAfterCommit(scheduleId);
        }
        referenceMapper.deleteCartsByStore(storeId);
        referenceMapper.deleteStorePackagesByStore(storeId);
    }

    @Override
    protected void fillComputed(List<StoreEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> deptIds = entities.stream()
                .map(StoreEntity::getDeptId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, String> names = lookup.deptNames(deptIds);
        for (int i = 0; i < entities.size(); i++) {
            Long deptId = entities.get(i).getDeptId();
            rows.get(i).put("deptName", deptId == null ? null : names.get(deptId));
        }
    }
}
