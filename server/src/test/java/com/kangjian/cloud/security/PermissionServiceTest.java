package com.kangjian.cloud.security;

import com.kangjian.cloud.admin.mapper.MenuMapper;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 权限点查询的单元测试。
 *
 * <p>要卡住的是四件事:超管通配、按角色取权限点、缓存(不每次打库)、读库失败时按"拒绝"处理。
 */
@ExtendWith(MockitoExtension.class)
class PermissionServiceTest {

    @Mock private MenuMapper menuMapper;
    @Mock private RoleMapper roleMapper;
    @InjectMocks private PermissionService permissionService;

    @Test
    @DisplayName("super_admin 走通配:任何权限点都放行,不依赖 sys_role_menu 配了多少行")
    void superAdminGetsWildcard() {
        given(roleMapper.selectRoleCodesByUserId(7L)).willReturn(List.of("super_admin"));

        assertThat(permissionService.permsOf(7L)).containsExactly(PermissionService.ALL);
        assertThat(permissionService.has(7L, "admin:rule:write")).isTrue();
        assertThat(permissionService.has(7L, "随便什么权限点")).isTrue();
    }

    @Test
    @DisplayName("普通角色:按菜单取权限点,读能过、写不能过")
    void operatorHasOnlyGrantedPerms() {
        given(roleMapper.selectRoleCodesByUserId(8L)).willReturn(List.of("operator"));
        given(menuMapper.selectPermsByUserId(8L))
                .willReturn(List.of("admin:package:read", "admin:checkin:write"));

        assertThat(permissionService.has(8L, "admin:package:read")).isTrue();
        assertThat(permissionService.has(8L, "admin:checkin:write")).isTrue();
        // 没授的写权限必须拒绝 —— 这正是"能看套餐但不能改套餐"
        assertThat(permissionService.has(8L, "admin:package:write")).isFalse();
    }

    @Test
    @DisplayName("60 秒内重复请求只查一次库")
    void cachesWithinTtl() {
        given(roleMapper.selectRoleCodesByUserId(9L)).willReturn(List.of("operator"));
        given(menuMapper.selectPermsByUserId(9L)).willReturn(List.of("admin:report:read"));

        permissionService.has(9L, "admin:report:read");
        permissionService.has(9L, "admin:report:write");
        permissionService.permsOf(9L);

        verify(menuMapper, times(1)).selectPermsByUserId(9L);
    }

    @Test
    @DisplayName("evict 之后立刻重新查库(改了角色要立即生效)")
    void evictReloadsFromDatabase() {
        given(roleMapper.selectRoleCodesByUserId(10L)).willReturn(List.of("operator"));
        given(menuMapper.selectPermsByUserId(10L)).willReturn(List.of("admin:report:read"));

        permissionService.permsOf(10L);
        permissionService.evict(10L);
        permissionService.permsOf(10L);

        verify(menuMapper, times(2)).selectPermsByUserId(10L);
    }

    @Test
    @DisplayName("用户没有任何角色:权限为空,不做隐式放行")
    void userWithoutRoleHasNothing() {
        given(roleMapper.selectRoleCodesByUserId(11L)).willReturn(List.of());

        assertThat(permissionService.permsOf(11L)).isEmpty();
        assertThat(permissionService.has(11L, "admin:package:read")).isFalse();
    }

    @Test
    @DisplayName("读权限表失败:按无权限处理(宁可 403,也不能默认放行)")
    void databaseFailureDeniesByDefault() {
        given(roleMapper.selectRoleCodesByUserId(12L)).willThrow(new RuntimeException("db down"));

        assertThat(permissionService.permsOf(12L)).isEqualTo(Set.of());
        assertThat(permissionService.has(12L, "admin:package:write")).isFalse();
    }

    @Test
    @DisplayName("userId 为空:不查库,直接拒绝")
    void nullUserDenied() {
        assertThat(permissionService.has(null, "admin:package:read")).isFalse();
        assertThat(permissionService.has(1L, null)).isFalse();
    }
}
