package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.DeptEntity;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * domain = dept → sys_dept(部门 / 机构树:总部 → 门店 → 科室)。
 * 前端列:id / deptName / parentName / leader / phone / userCount / sort / status
 *
 * <p>表里列叫 name,前端要 deptName;用户数 userCount 走 sys_user 的 GROUP BY。
 * parentName 由父 id 一次 IN 查出来(顶级部门没有父 → null,前端显示 —)。
 */
@Component
@RequiredArgsConstructor
public class DeptAdminHandler extends AdminCrudHandler<DeptEntity> {

    /** sys_dept.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final DeptMapper deptMapper;
    private final AdminLookupService lookup;

    @Override
    public String domain() {
        return "dept";
    }

    @Override
    protected String label() {
        return "部门";
    }

    @Override
    protected BaseMapper<DeptEntity> mapper() {
        return deptMapper;
    }

    @Override
    protected DeptEntity newEntity() {
        return new DeptEntity();
    }

    @Override
    protected Long idOf(DeptEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:部门名称 / 负责人
        return List.of("name", "leader", "phone");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(DeptEntity entity) {
        entity.setParentId(0L);
        entity.setAncestors("0");   // NOT NULL DEFAULT ''
        entity.setType("DEPT");     // HQ 总部 / STORE 门店 / DEPT 科室
        entity.setSort(0);
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(DeptEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("deptName", entity.getName());
        row.put("parentName", null);    // fillComputed 里补
        row.put("leader", entity.getLeader());
        row.put("phone", entity.getPhone());
        row.put("userCount", 0);        // fillComputed 里补
        row.put("sort", entity.getSort());
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, DeptEntity entity) {
        String deptName = text(dto, "deptName");
        if (deptName != null) {
            if (!StringUtils.hasText(deptName)) {
                throw new BizException("部门名称不能为空");
            }
            entity.setName(deptName);
        }
        String leader = text(dto, "leader");
        if (leader != null) {
            entity.setLeader(leader);
        }
        String phone = text(dto, "phone");
        if (phone != null) {
            entity.setPhone(phone);
        }
        Integer sort = intOf(dto, "sort");
        if (sort != null) {
            entity.setSort(sort);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // parentName 是只读列;parentId / type / ancestors 前端没有 → 不收,保留原值
    }

    @Override
    protected void beforeInsert(DeptEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("部门名称不能为空");
        }
    }

    @Override
    protected void fillComputed(List<DeptEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> parentIds = entities.stream()
                .map(DeptEntity::getParentId)
                .filter(id -> id != null && id > 0)
                .toList();
        List<Long> deptIds = entities.stream().map(DeptEntity::getId).filter(Objects::nonNull).toList();
        Map<Long, String> parentNames = lookup.deptNames(parentIds);
        Map<Long, Long> userCounts = lookup.userCountByDept(deptIds);
        for (int i = 0; i < entities.size(); i++) {
            DeptEntity dept = entities.get(i);
            Long parentId = dept.getParentId();
            rows.get(i).put("parentName", parentId == null || parentId == 0 ? null : parentNames.get(parentId));
            rows.get(i).put("userCount", dept.getId() == null ? 0L : userCounts.getOrDefault(dept.getId(), 0L));
        }
    }
}
