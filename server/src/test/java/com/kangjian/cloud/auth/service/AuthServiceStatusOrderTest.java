package com.kangjian.cloud.auth.service;

import com.kangjian.cloud.auth.dto.LoginDTO;
import com.kangjian.cloud.auth.vo.LoginVO;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.security.JwtUtil;
import com.kangjian.cloud.security.PermissionService;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 登录状态校验的顺序:必须先判禁用、再清失败计数。
 *
 * <p><b>为什么加这个测试</b>:老实现是 {@code onSuccess(account)} 在 {@code status == 0} 检查之前。
 * 被禁用的账号只要密码猜对一次,失败计数就被清零 —— 攻击者可以拿禁用账号无限次试密码,
 * 锁定机制对这类账号完全失效。
 *
 * <p>同时钉住另一头:状态检查必须在密码校验<b>之后</b>,否则「账号是否被禁用」会变成
 * 探测账号是否存在的旁路(输错密码也能知道这个账号被禁用了)。
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceStatusOrderTest {

    @Mock
    private CustomerMapper customerMapper;
    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private EmailCodeService emailCodeService;
    @Mock
    private LoginAttemptService loginAttemptService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private PermissionService permissionService;

    @InjectMocks
    private AuthService authService;

    private static LoginDTO loginDto(String account, String password) {
        LoginDTO dto = new LoginDTO();
        dto.setAccount(account);
        dto.setPassword(password);
        return dto;
    }

    private static CustomerEntity customer(int status) {
        CustomerEntity c = new CustomerEntity();
        c.setId(1L);
        c.setEmail("a@b.com");
        c.setUsername("alice");
        c.setPassword("HASH");
        c.setStatus(status);
        return c;
    }

    private static SysUser admin(int status) {
        SysUser u = new SysUser();
        u.setId(1L);
        u.setUsername("admin");
        u.setPassword("HASH");
        u.setStatus(status);
        return u;
    }

    /* ==================== C 端 ==================== */

    @Test
    @DisplayName("★ 禁用账号 + 正确密码:报错,且绝不清空失败计数")
    void passwordLogin_disabled_doesNotClearFailCount() {
        given(customerMapper.selectOne(any())).willReturn(customer(0));
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(true);

        assertThatThrownBy(() -> authService.passwordLogin(loginDto("alice", "right"), "1.2.3.4"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("账号已被禁用");

        // 关键:老实现会先 onSuccess 清空计数,锁定机制对禁用账号就失效了
        verify(loginAttemptService, never()).onSuccess(anyString());
        // 也不该写登录时间 —— 这次登录并没有成功
        verify(customerMapper, never()).updateById(any(CustomerEntity.class));
    }

    @Test
    @DisplayName("禁用账号 + 错误密码:仍计入失败(锁定对禁用账号照常生效)")
    void passwordLogin_disabledWrongPassword_countsFail() {
        given(customerMapper.selectOne(any())).willReturn(customer(0));
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(false);

        assertThatThrownBy(() -> authService.passwordLogin(loginDto("alice", "wrong"), "1.2.3.4"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("账号或密码错误");

        verify(loginAttemptService).onFail("alice");
        verify(loginAttemptService, never()).onSuccess(anyString());
    }

    @Test
    @DisplayName("正常账号 + 正确密码:清空计数并登录成功")
    void passwordLogin_normal_success() {
        given(customerMapper.selectOne(any())).willReturn(customer(1));
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(true);
        given(jwtUtil.create(any(), anyString(), anyString())).willReturn("TOKEN");

        LoginVO vo = authService.passwordLogin(loginDto("alice", "right"), "1.2.3.4");

        verify(loginAttemptService).onSuccess("alice");
        verify(customerMapper).updateById(any(CustomerEntity.class));
        org.assertj.core.api.Assertions.assertThat(vo.getToken()).isEqualTo("TOKEN");
    }

    /* ==================== MIS 端 ==================== */

    @Test
    @DisplayName("★ 停用管理员 + 正确密码:报错,且绝不清空失败计数")
    void adminLogin_disabled_doesNotClearFailCount() {
        given(sysUserMapper.selectOne(any())).willReturn(admin(0));
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("admin", "right", "1.2.3.4"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("账号已停用");

        verify(loginAttemptService, never()).onSuccess(anyString());
        verify(sysUserMapper, never()).updateById(any(SysUser.class));
        // 也不该发 token
        verify(jwtUtil, never()).create(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("停用管理员 + 错误密码:仍计入失败")
    void adminLogin_disabledWrongPassword_countsFail() {
        given(sysUserMapper.selectOne(any())).willReturn(admin(0));
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(false);

        assertThatThrownBy(() -> authService.adminLogin("admin", "wrong", "1.2.3.4"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("用户名或密码错误");

        verify(loginAttemptService).onFail("admin:admin");
        verify(loginAttemptService, never()).onSuccess(anyString());
    }

    @Test
    @DisplayName("正常管理员 + 正确密码:清空计数并发 token")
    void adminLogin_normal_success() {
        given(sysUserMapper.selectOne(any())).willReturn(admin(1));
        given(passwordEncoder.matches(anyString(), anyString())).willReturn(true);
        given(jwtUtil.create(any(), anyString(), anyString())).willReturn("TOKEN");
        given(permissionService.rolesOf(1L)).willReturn(List.of("admin"));
        given(permissionService.permsOf(1L)).willReturn(java.util.Set.of("package:view"));

        LoginVO vo = authService.adminLogin("admin", "right", "1.2.3.4");

        verify(loginAttemptService).onSuccess("admin:admin");
        verify(sysUserMapper).updateById(any(SysUser.class));
        org.assertj.core.api.Assertions.assertThat(vo.getToken()).isEqualTo("TOKEN");
    }
}
