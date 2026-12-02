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
 * 初始化 MIS 管理员账号:仅在 sys_user 表为空时执行(空库 / 新机器)。
 * <p>
 * V2__seed.sql 的注释写明管理员由启动时用 BCrypt 生成,但此前没有对应实现,
 * 干净库上管理端登录始终失败,本类补齐这一引导步骤。
 * <p>
 * 安全边界:仅在 sys_user 全表为空时插入,已有账号的库不会被改动;
 * 默认密码 123456 仅用于本地和演示,生产环境登录后应立即修改。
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
        Long userCount = sysUserMapper.selectCount(null);
        if (userCount != null && userCount > 0) {
            return;     // 已有员工账号:一个字节都不动
        }
        try {
            SysUser admin = new SysUser();
            admin.setUsername(DEFAULT_USERNAME);
            admin.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
            admin.setRealName(DEFAULT_REAL_NAME);
            admin.setStatus(1);
            admin.setRemark("MIS 内置管理员(AdminAccountInitializer 首次启动创建)");
            sysUserMapper.insert(admin);

            RoleEntity role = roleMapper.selectOne(new QueryWrapper<RoleEntity>()
                    .eq("role_code", DEFAULT_ROLE_CODE)
                    .last("limit 1"));
            if (role == null) {
                role = new RoleEntity();
                role.setRoleCode(DEFAULT_ROLE_CODE);
                role.setRoleName(DEFAULT_ROLE_NAME);
                role.setDataScope(1);
                role.setSort(0);
                role.setStatus(1);
                role.setRemark("MIS 内置角色(AdminAccountInitializer 首次启动创建)");
                roleMapper.insert(role);
            }

            UserRoleEntity link = new UserRoleEntity();
            link.setUserId(admin.getId());
            link.setRoleId(role.getId());
            userRoleMapper.insert(link);

            log.info("[MIS] 空库初始化完成:管理员账号 {} / {} ,角色 {}", DEFAULT_USERNAME, DEFAULT_PASSWORD,
                    role.getRoleName());
        } catch (DuplicateKeyException e) {
            // 多实例同时启动时可能撞 uk_user_username:说明已经被别的实例建好了,忽略即可
            log.warn("[MIS] 管理员账号已由其它实例初始化,跳过");
        }
    }
}
