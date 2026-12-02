package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.DeptEntity;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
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
 * <p>★ 门店和部门是一对一的(pms_store.dept_id NOT NULL + uk_store_dept):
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
