package com.kangjian.cloud.admin.bootstrap;

import com.kangjian.cloud.admin.entity.RoleEntity;
import com.kangjian.cloud.admin.entity.UserRoleEntity;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import com.kangjian.cloud.admin.mapper.UserRoleMapper;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 内置账号与内置角色的引导测试。
 *
 * <p>卡住的是一个真实故障:admin 账号比 RBAC 早的库,sys_user 非空 →
 * 初始化器跳过建人,super_admin 角色却从没被创建 → admin 零角色 →
 * permissions 空数组 → 管理端整站 403。所以"角色存在"必须与"账号为空"解耦。
 */
@ExtendWith(MockitoExtension.class)
class AdminAccountInitializerTest {

    @Mock private SysUserMapper sysUserMapper;
    @Mock private RoleMapper roleMapper;
    @Mock private UserRoleMapper userRoleMapper;
    @Mock private PasswordEncoder passwordEncoder;

    @InjectMocks private AdminAccountInitializer initializer;

    @Test
    @DisplayName("空库:建管理员 + 建角色 + 挂角色,一次到位")
    void bootstrapsEmptyDatabase() {
        given(sysUserMapper.selectCount(any())).willReturn(0L);
        given(roleMapper.selectOne(any())).willReturn(null);
        given(roleMapper.insert(any(RoleEntity.class))).willAnswer(inv -> {
            inv.getArgument(0, RoleEntity.class).setId(9L);
            return 1;
        });
        given(sysUserMapper.insert(any(SysUser.class))).willAnswer(inv -> {
            inv.getArgument(0, SysUser.class).setId(1L);
            return 1;
        });
        given(passwordEncoder.encode("123456")).willReturn("$2a$encoded");

        initializer.run(null);

        ArgumentCaptor<UserRoleEntity> link = ArgumentCaptor.forClass(UserRoleEntity.class);
        verify(userRoleMapper).insert(link.capture());
        assertThat(link.getValue().getUserId()).isEqualTo(1L);
        assertThat(link.getValue().getRoleId()).isEqualTo(9L);
    }

    @Test
    @DisplayName("老库(有账号、无 super_admin 角色):补建角色并补挂,不建人")
    void repairsLegacyDatabaseWithoutSuperRole() {
        given(sysUserMapper.selectCount(any())).willReturn(3L);
        given(roleMapper.selectOne(any())).willReturn(null, null);   // 首查没有,插入后再查也没有(用返回值收尾)
        given(roleMapper.insert(any(RoleEntity.class))).willAnswer(inv -> {
            inv.getArgument(0, RoleEntity.class).setId(2L);
            return 1;
        });
        SysUser admin = new SysUser();
        admin.setId(1L);
        admin.setUsername("admin");
        given(sysUserMapper.selectOne(any())).willReturn(admin);
        given(userRoleMapper.selectCount(any())).willReturn(0L);

        initializer.run(null);

        ArgumentCaptor<RoleEntity> role = ArgumentCaptor.forClass(RoleEntity.class);
        verify(roleMapper).insert(role.capture());
        assertThat(role.getValue().getRoleCode()).isEqualTo("super_admin");

        ArgumentCaptor<UserRoleEntity> link = ArgumentCaptor.forClass(UserRoleEntity.class);
        verify(userRoleMapper).insert(link.capture());
        assertThat(link.getValue().getUserId()).isEqualTo(1L);
        assertThat(link.getValue().getRoleId()).isEqualTo(2L);
        verify(sysUserMapper, never()).insert(any(SysUser.class));   // 绝不动已有账号
    }

    @Test
    @DisplayName("admin 已配过角色:一个字节都不改(运维的授权不能被覆盖)")
    void leavesExistingRoleAssignmentAlone() {
        given(sysUserMapper.selectCount(any())).willReturn(2L);
        RoleEntity superRole = new RoleEntity();
        superRole.setId(2L);
        superRole.setRoleCode("super_admin");
        given(roleMapper.selectOne(any())).willReturn(superRole);
        SysUser admin = new SysUser();
        admin.setId(1L);
        admin.setUsername("admin");
        given(sysUserMapper.selectOne(any())).willReturn(admin);
        given(userRoleMapper.selectCount(any())).willReturn(1L);

        initializer.run(null);

        verify(userRoleMapper, never()).insert(any(UserRoleEntity.class));
        verify(sysUserMapper, never()).insert(any(SysUser.class));
        verify(roleMapper, never()).insert(any(RoleEntity.class));
    }
}
