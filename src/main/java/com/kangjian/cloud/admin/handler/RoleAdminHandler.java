package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.RoleEntity;
import com.kangjian.cloud.admin.entity.RoleMenuEntity;
import com.kangjian.cloud.admin.entity.UserRoleEntity;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import com.kangjian.cloud.admin.mapper.RoleMenuMapper;
import com.kangjian.cloud.admin.mapper.UserRoleMapper;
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
 * domain = role → sys_role(角色)。
 * 前端列:id / roleCode / roleName / menuCount / userCount / dataScope / status
 * 计算字段:menuCount(sys_role_menu)、userCount(sys_user_role),都是一次 GROUP BY。
 * 删除:先清掉 sys_role_menu / sys_user_role 里该角色的关联行,再逻辑删角色。
 */
@Component
@RequiredArgsConstructor
public class RoleAdminHandler extends AdminCrudHandler<RoleEntity> {

    /** sys_role.data_scope:1 全部 / 2 本门店 / 3 本人 */
    private static final Map<String, Integer> DATA_SCOPE = dict("全部", 1, "本门店", 2, "本人", 3);
    private static final Map<Integer, String> DATA_SCOPE_TEXT = invert(DATA_SCOPE);
    /** sys_role.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final RoleMapper roleMapper;
    private final RoleMenuMapper roleMenuMapper;
    private final UserRoleMapper userRoleMapper;
    private final AdminLookupService lookup;

    @Override
    public String domain() {
        return "role";
    }

    @Override
    protected String label() {
        return "角色";
    }

    @Override
    protected BaseMapper<RoleEntity> mapper() {
        return roleMapper;
    }

    @Override
    protected RoleEntity newEntity() {
        return new RoleEntity();
    }

    @Override
    protected Long idOf(RoleEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:角色编码 / 名称
        return List.of("role_code", "role_name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(RoleEntity entity) {
        entity.setDataScope(1);
        entity.setSort(0);
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(RoleEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("roleCode", entity.getRoleCode());
        row.put("roleName", entity.getRoleName());
        row.put("menuCount", 0);        // fillComputed 里补
        row.put("userCount", 0);        // fillComputed 里补
        row.put("dataScope", labelOf(DATA_SCOPE_TEXT, entity.getDataScope()));
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, RoleEntity entity) {
        String roleCode = text(dto, "roleCode");
        if (roleCode != null) {
            if (!StringUtils.hasText(roleCode)) {
                throw new BizException("角色编码不能为空");
            }
            entity.setRoleCode(roleCode);
        }
        String roleName = text(dto, "roleName");
        if (roleName != null) {
            if (!StringUtils.hasText(roleName)) {
                throw new BizException("角色名称不能为空");
            }
            entity.setRoleName(roleName);
        }
        Integer dataScope = codeOf(DATA_SCOPE, text(dto, "dataScope"), "数据范围");
        if (dataScope != null) {
            entity.setDataScope(dataScope);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
    }

    @Override
    protected void beforeInsert(RoleEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getRoleCode())) {
            throw new BizException("角色编码不能为空");
        }
        if (!StringUtils.hasText(entity.getRoleName())) {
            throw new BizException("角色名称不能为空");
        }
    }

    @Override
    protected void beforeDelete(RoleEntity entity) {
        // 关联表没有逻辑删除列,直接物理清掉;不清会留下指向已删角色的孤儿行
        roleMenuMapper.delete(new QueryWrapper<RoleMenuEntity>().eq("role_id", entity.getId()));
        userRoleMapper.delete(new QueryWrapper<UserRoleEntity>().eq("role_id", entity.getId()));
    }

    @Override
    protected void fillComputed(List<RoleEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> ids = entities.stream().map(RoleEntity::getId).filter(Objects::nonNull).toList();
        Map<Long, Long> menuCounts = lookup.menuCountByRole(ids);
        Map<Long, Long> userCounts = lookup.userCountByRole(ids);
        for (int i = 0; i < entities.size(); i++) {
            Long id = entities.get(i).getId();
            rows.get(i).put("menuCount", id == null ? 0L : menuCounts.getOrDefault(id, 0L));
            rows.get(i).put("userCount", id == null ? 0L : userCounts.getOrDefault(id, 0L));
        }
    }
}
