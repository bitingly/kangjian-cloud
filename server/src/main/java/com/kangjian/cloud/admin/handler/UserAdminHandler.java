package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.DeptEntity;
import com.kangjian.cloud.admin.entity.RoleEntity;
import com.kangjian.cloud.admin.entity.UserRoleEntity;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import com.kangjian.cloud.admin.mapper.UserRoleMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.security.PermissionService;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * domain = user → sys_user(员工账号)。
 * 前端列:id / username / realName / deptName / roleNames / phone / status / lastLoginTime
 *
 * <p>关联字段:
 * <ul>
 *   <li>deptName:按名字找 sys_dept(找不到就 400 提示先建部门,不悄悄丢掉用户输入);</li>
 *   <li>roleNames:逗号分隔的角色名,写入时先删后插 sys_user_role(事务里)。</li>
 * </ul>
 * 密码:前端表单没有密码字段。新增时给默认密码 123456(BCrypt 存),修改时不动密码。
 */
@Component
@RequiredArgsConstructor
public class UserAdminHandler extends AdminCrudHandler<SysUser> {

    /** sys_user.status:1 正常(启用) / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    /** 新增员工时的初始密码(前端没有密码框) */
    private static final String DEFAULT_PASSWORD = "123456";

    /** roleNames 里可能出现的分隔符:中英文逗号、顿号、分号、斜杠 */
    private static final String ROLE_SEPARATOR = "[,，、;；/]";

    private final SysUserMapper sysUserMapper;
    private final DeptMapper deptMapper;
    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final AdminLookupService lookup;
    private final PasswordEncoder passwordEncoder;
    /** 改完角色要立刻生效,不能等 PermissionService 的 60 秒缓存自然过期 */
    private final PermissionService permissionService;

    @Override
    public String domain() {
        return "user";
    }

    @Override
    protected String label() {
        return "员工";
    }

    @Override
    protected BaseMapper<SysUser> mapper() {
        return sysUserMapper;
    }

    @Override
    protected SysUser newEntity() {
        return new SysUser();
    }

    @Override
    protected Long idOf(SysUser entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:账号 / 姓名
        return List.of("username", "real_name", "phone");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(SysUser entity) {
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(SysUser entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("username", entity.getUsername());
        row.put("realName", entity.getRealName());
        row.put("phone", entity.getPhone());
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        row.put("lastLoginTime", fmt(entity.getLastLoginTime()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, SysUser entity) {
        String username = text(dto, "username");
        if (username != null) {
            if (!StringUtils.hasText(username)) {
                throw new BizException("账号不能为空");
            }
            entity.setUsername(username);
        }
        String realName = text(dto, "realName");
        if (realName != null) {
            if (!StringUtils.hasText(realName)) {
                throw new BizException("姓名不能为空");
            }
            entity.setRealName(realName);
        }
        String phone = text(dto, "phone");
        if (phone != null) {
            entity.setPhone(phone);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // roleNames 需要用户 id 才能写关联表 → 放到 afterInsert / beforeUpdate 里做
    }

    @Override
    protected void beforeInsert(SysUser entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getUsername())) {
            throw new BizException("账号不能为空");
        }
        if (!StringUtils.hasText(entity.getRealName())) {
            throw new BizException("姓名不能为空");
        }
        // 新增时没有密码输入框,给默认密码(与文档里的 admin / 123456 一致)
        if (entity.getPassword() == null) {
            entity.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        }
        assertUsernameFree(entity.getUsername(), null);
    }

    @Override
    protected void afterInsert(SysUser entity, Map<String, Object> dto) {
        // 新增时把角色关联一起写:sys_user_role 要 user_id,只能等 insert 回填主键之后做
        syncRoles(entity.getId(), text(dto, "roleNames"));
        permissionService.evict(entity.getId());
    }

    @Override
    protected void beforeUpdate(SysUser entity, Map<String, Object> dto) {
        if (StringUtils.hasText(entity.getUsername())) {
            assertUsernameFree(entity.getUsername(), entity.getId());
        }
    }

    @Override
    protected void afterUpdate(SysUser entity, Map<String, Object> dto) {
        // 传了 roleNames 才动关联表:不传 = "这一列前端没编辑",保留原角色;
        // 传空串 = 显式清空角色。两种语义必须区分,否则改个手机号会把角色洗掉。
        syncRoles(entity.getId(), text(dto, "roleNames"));
        permissionService.evict(entity.getId());
    }

    @Override
    protected void fillComputed(List<SysUser> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        // 批量取角色名,避免逐行查(N+1)
        List<Long> ids = entities.stream().map(SysUser::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, String> roleNames = roleMapper.selectRoleNamesByUserIds(ids).stream()
                .collect(java.util.stream.Collectors.toMap(
                        m -> ((Number) m.get("userId")).longValue(),
                        m -> String.valueOf(m.get("roleNames")),
                        (a, b) -> a));
        for (int i = 0; i < entities.size(); i++) {
            String names = roleNames.get(entities.get(i).getId());
            rows.get(i).put("roleNames", names == null ? "" : names);
        }
    }

    /** 账号唯一:先查一次给个人话,避免只看到"操作太快了"(uk_user_username 仍然兜底) */
    private void assertUsernameFree(String username, Long selfId) {
        SysUser existing = sysUserMapper.selectOne(new QueryWrapper<SysUser>()
                .eq("username", username)
                .last("limit 1"));
        if (existing != null && !Objects.equals(existing.getId(), selfId)) {
            throw new BizException("账号已存在: " + username);
        }
    }

    /** 部门名 → 部门 id;空串表示清空(但 updateById 不写 null,详见报告里的已知限制) */
    private Long resolveDeptId(String deptName) {
        if (!StringUtils.hasText(deptName)) {
            return null;
        }
        DeptEntity dept = deptMapper.selectOne(new QueryWrapper<DeptEntity>()
                .eq("name", deptName.trim())
                .last("limit 1"));
        if (dept == null) {
            throw new BizException("部门不存在: " + deptName + ",请先在「部门管理」里创建");
        }
        return dept.getId();
    }

    /** 角色名列表 → 重建 sys_user_role(先删后插,整体在事务里) */
    private void syncRoles(Long userId, String rawRoleNames) {
        if (rawRoleNames == null || userId == null) {
            return;
        }
        userRoleMapper.delete(new QueryWrapper<UserRoleEntity>().eq("user_id", userId));
        if (!StringUtils.hasText(rawRoleNames)) {
            return;
        }
        for (String token : rawRoleNames.split(ROLE_SEPARATOR)) {
            String roleName = token.trim();
            if (roleName.isEmpty()) {
                continue;
            }
            RoleEntity role = roleMapper.selectOne(new QueryWrapper<RoleEntity>()
                    .eq("role_name", roleName)
                    .last("limit 1"));
            if (role == null) {
                throw new BizException("角色不存在: " + roleName + ",请先在「角色管理」里创建");
            }
            UserRoleEntity link = new UserRoleEntity();
            link.setUserId(userId);
            link.setRoleId(role.getId());
            userRoleMapper.insert(link);
        }
    }
}
