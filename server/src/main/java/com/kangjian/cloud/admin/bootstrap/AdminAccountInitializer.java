package com.kangjian.cloud.admin.bootstrap;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.kangjian.cloud.admin.entity.RoleEntity;
import com.kangjian.cloud.admin.entity.UserRoleEntity;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import com.kangjian.cloud.admin.mapper.UserRoleMapper;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 初始化 MIS 管理员账号与内置超管角色。
 * <p>
 * 两件事分两个层次做,不能混:
 * <ul>
 *   <li><b>账号</b>(admin / 123456)只在 sys_user 全表为空时创建 —— 已有账号的库一个字节都不动;</li>
 *   <li><b>角色</b>(super_admin)每次启动都确保存在,并且内置 admin 至少挂着它。</li>
 * </ul>
 * 为什么角色要单独兜底:V21 的授权脚本用 {@code JOIN sys_role ON role_code='super_admin'}
 * 给 admin 挂角色,而那个角色原先只在本类"syu_user 为空"的分支里创建。
 * 对"admin 账号比 RBAC 早"的老库,初始化器直接 return,角色永远不存在,
 * V21 的兜底 JOIN 命中 0 行 —— 结果是管理员登录成功但 permissions 为空,
 * 管理端整站 403,人却被自己的权限系统锁在门外。V25 迁移做了同样的补齐,
 * 这里再兜一层,是为了让"手工删过角色"的现场重启一次就能恢复。
 * <p>
 * 安全边界:只在 admin <b>一个角色都没有</b>时补挂;已经配过角色的库不碰,
 * 免得把运维刻意调整过的授权覆盖回去。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminAccountInitializer implements ApplicationRunner {

    private static final String DEFAULT_USERNAME = "admin";
    private static final String DEFAULT_PASSWORD = "123456";
    private static final String DEFAULT_REAL_NAME = "超级管理员";
    private static final String DEFAULT_ROLE_CODE = "super_admin";
    private static final String DEFAULT_ROLE_NAME = "超级管理员";

    private final SysUserMapper sysUserMapper;
    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) {
        RoleEntity superRole = ensureSuperRole();

        Long userCount = sysUserMapper.selectCount(null);
        if (userCount != null && userCount > 0) {
            ensureAdminHasRole(superRole);       // 已有账号:只补角色,不建人
            return;
        }

        try {
            SysUser admin = new SysUser();
            admin.setUsername(DEFAULT_USERNAME);
            admin.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
            admin.setRealName(DEFAULT_REAL_NAME);
            admin.setStatus(1);
            admin.setRemark("MIS 内置管理员(AdminAccountInitializer 首次启动创建)");
            sysUserMapper.insert(admin);

            UserRoleEntity link = new UserRoleEntity();
            link.setUserId(admin.getId());
            link.setRoleId(superRole.getId());
            userRoleMapper.insert(link);

            log.info("[MIS] 空库初始化完成:管理员账号 {} / {} ,角色 {}", DEFAULT_USERNAME, DEFAULT_PASSWORD,
                    superRole.getRoleName());
        } catch (DuplicateKeyException e) {
            // 多实例同时启动时可能撞 uk_user_username:说明已经被别的实例建好了,忽略即可
            log.warn("[MIS] 管理员账号已由其它实例初始化,跳过");
        }
    }

    /** 内置超管角色:不存在就建;并发建冲突时回查(多实例同时启动) */
    private RoleEntity ensureSuperRole() {
        RoleEntity role = findSuperRole();
        if (role != null) {
            return role;
        }
        RoleEntity created = new RoleEntity();
        created.setRoleCode(DEFAULT_ROLE_CODE);
        created.setRoleName(DEFAULT_ROLE_NAME);
        created.setDataScope(1);
        created.setSort(0);
        created.setStatus(1);
        created.setRemark("MIS 内置角色(AdminAccountInitializer 确保存在)");
        try {
            roleMapper.insert(created);
            log.info("[MIS] 内置角色 {} 已创建 id={}", DEFAULT_ROLE_CODE, created.getId());
            return created;
        } catch (DuplicateKeyException e) {
            RoleEntity existing = findSuperRole();
            if (existing == null) {
                throw e;        // 不是"别人抢先建"的冲突,不能吞
            }
            return existing;
        }
    }

    /**
     * 老库兜底:admin 存在但没有任何角色时,挂上 super_admin。
     * 只处理"零角色"这一种状态 —— 有角色说明有人配过,不再插手。
     */
    private void ensureAdminHasRole(RoleEntity superRole) {
        SysUser admin = sysUserMapper.selectOne(new QueryWrapper<SysUser>()
                .eq("username", DEFAULT_USERNAME)
                .last("limit 1"));
        if (admin == null) {
            return;
        }
        Long links = userRoleMapper.selectCount(new QueryWrapper<UserRoleEntity>()
                .eq("user_id", admin.getId()));
        if (links != null && links > 0) {
            return;
        }
        UserRoleEntity link = new UserRoleEntity();
        link.setUserId(admin.getId());
        link.setRoleId(superRole.getId());
        userRoleMapper.insert(link);
        log.warn("[MIS] 内置管理员 {} 没有任何角色,已补挂 {} —— 不补的话管理端会整站 403",
                DEFAULT_USERNAME, DEFAULT_ROLE_CODE);
    }

    private RoleEntity findSuperRole() {
        return roleMapper.selectOne(new QueryWrapper<RoleEntity>()
                .eq("role_code", DEFAULT_ROLE_CODE)
                .last("limit 1"));
    }
}
