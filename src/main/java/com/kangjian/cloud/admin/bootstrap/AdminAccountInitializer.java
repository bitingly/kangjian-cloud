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
 * 初始化 MIS 管理员账号 —— 仅当 sys_user 表【一条记录都没有】时执行(空库 / 新机器)。
 *
 * <p>为什么需要它:V2__seed.sql 第 2 行的注释写着"管理员账号由 AdminSeeder 在启动时用 BCrypt 生成
 * (admin / 123456)",但代码里从来没有这个类,也没有任何迁移插入 sys_user ——
 * 也就是说干净库上 /api/admin/auth/login 永远返回"用户名或密码错误"。
 * 这个类是补齐那条注释对应的启动引导。
 *
 * <p>★ 安全边界:
 * <ul>
 *   <li>只在 sys_user 全表为空时插入,已有任何员工账号的库【绝不会】被动;</li>
 *   <li>密码 123456 只用于本地/演示,生产请登录后立刻改(或者删掉本类,用 V 迁移插入自己的管理员)。</li>
 * </ul>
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
