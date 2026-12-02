package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.MenuEntity;
import com.kangjian.cloud.admin.entity.RoleMenuEntity;
import com.kangjian.cloud.admin.mapper.MenuMapper;
import com.kangjian.cloud.admin.mapper.RoleMenuMapper;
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
 * domain = menu → sys_menu(目录 / 菜单 / 按钮)。
 * 前端列:id / menuName / parentName / type / path / perms / sort / status
 *
 * <p>★ 表里列叫 name,前端要 menuName → 在 toVO / fromDTO 里改名。
 * ★ type 前端是中文(目录/菜单/按钮),库里是 CHAR(1) M/F/B。
 * ★ parentName 由父 id 批量查(一次 IN,不分页也不 N+1);顶级菜单没有父 → null,前端显示 —。
 */
@Component
@RequiredArgsConstructor
public class MenuAdminHandler extends AdminCrudHandler<MenuEntity> {

    /** sys_menu.type:M 目录 / F 菜单 / B 按钮(字符串↔字符串,不能复用 statusOf) */
    private static final Map<String, String> TYPE = Map.of("目录", "M", "菜单", "F", "按钮", "B");
    private static final Map<String, String> TYPE_TEXT = Map.of("M", "目录", "F", "菜单", "B", "按钮");
    /** sys_menu.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final MenuMapper menuMapper;
    private final RoleMenuMapper roleMenuMapper;
    private final AdminLookupService lookup;

    @Override
    public String domain() {
        return "menu";
    }

    @Override
    protected String label() {
        return "菜单";
    }

    @Override
    protected BaseMapper<MenuEntity> mapper() {
        return menuMapper;
    }

    @Override
    protected MenuEntity newEntity() {
        return new MenuEntity();
    }

    @Override
    protected Long idOf(MenuEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:菜单名称 / 权限码
        return List.of("name", "perms", "path");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(MenuEntity entity) {
        entity.setParentId(0L);
        entity.setType("F");
        entity.setSort(0);
        entity.setVisible(1);
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(MenuEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("menuName", entity.getName());
        row.put("parentName", null);    // fillComputed 里补
        row.put("type", entity.getType() == null ? null : TYPE_TEXT.getOrDefault(entity.getType(), entity.getType()));
        row.put("path", entity.getPath());
        row.put("perms", entity.getPerms());
        row.put("sort", entity.getSort());
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, MenuEntity entity) {
        String menuName = text(dto, "menuName");
        if (menuName != null) {
            if (!StringUtils.hasText(menuName)) {
                throw new BizException("菜单名称不能为空");
            }
            entity.setName(menuName);
        }
        String type = typeCode(text(dto, "type"));
        if (type != null) {
            entity.setType(type);
        }
        String path = text(dto, "path");
        if (path != null) {
            entity.setPath(path);
        }
        String perms = text(dto, "perms");
        if (perms != null) {
            entity.setPerms(perms);
        }
        Integer sort = intOf(dto, "sort");
        if (sort != null) {
            entity.setSort(sort);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // parentName 是只读列;父 id / component / icon / visible 前端没有 → 不收,保留原值
    }

    @Override
    protected void beforeInsert(MenuEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("菜单名称不能为空");
        }
    }

    /** 目录 / 菜单 / 按钮 → M / F / B;也接受直接传 M / F / B */
    private static String typeCode(String chinese) {
        if (!StringUtils.hasText(chinese)) {
            return null;
        }
        String key = chinese.trim();
        String code = TYPE.get(key);
        if (code == null && TYPE_TEXT.containsKey(key)) {
            code = key;
        }
        if (code == null) {
            throw new BizException("「类型」不支持的值: " + key + "(可选: 目录 / 菜单 / 按钮)");
        }
        return code;
    }

    @Override
    protected void beforeDelete(MenuEntity entity) {
        roleMenuMapper.delete(new QueryWrapper<RoleMenuEntity>().eq("menu_id", entity.getId()));
    }

    @Override
    protected void fillComputed(List<MenuEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> parentIds = entities.stream()
                .map(MenuEntity::getParentId)
                .filter(id -> id != null && id > 0)
                .toList();
        Map<Long, String> parentNames = lookup.menuNames(parentIds);
        for (int i = 0; i < entities.size(); i++) {
            Long parentId = entities.get(i).getParentId();
            rows.get(i).put("parentName", parentId == null || parentId == 0 ? null : parentNames.get(parentId));
        }
    }
}
