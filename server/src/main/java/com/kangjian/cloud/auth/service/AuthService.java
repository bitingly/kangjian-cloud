package com.kangjian.cloud.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kangjian.cloud.auth.dto.LoginDTO;
import com.kangjian.cloud.auth.dto.RegisterDTO;
import com.kangjian.cloud.auth.vo.LoginVO;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.security.JwtUtil;
import com.kangjian.cloud.security.PermissionService;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final CustomerMapper customerMapper;
    private final SysUserMapper sysUserMapper;
    private final JwtUtil jwtUtil;
    private final EmailCodeService emailCodeService;
    private final LoginAttemptService loginAttemptService;
    private final PasswordEncoder passwordEncoder;
    /** MIS 端按角色取权限点。C 端登录不走它 */
    private final PermissionService permissionService;

    /* ==================== C 端:注册 ==================== */
    public LoginVO register(RegisterDTO dto) {
        if (!dto.getPassword().equals(dto.getConfirmPassword())) {
            throw new BizException("两次输入的密码不一致");
        }

        String email = dto.getEmail().trim().toLowerCase(Locale.ROOT);
        String username = dto.getUsername().trim();

        // 先验证码:没码的人连"邮箱是否已注册"都探测不到
        // 验证码是一次性的(验完即删)。若随后因用户名被占而失败,
        //   用户改个名字再交会撞"请先获取验证码",被迫重新收邮件。
        //   所以第一次验通过后换发 10 分钟通行证,同一邮箱重试注册时凭它跳过 verify。
        if (!emailCodeService.isVerified(email)) {
            emailCodeService.verify(email, dto.getCode());
            emailCodeService.grantVerified(email);
        }

        if (findByEmail(email) != null) {
            throw new BizException("该邮箱已注册");
        }
        if (findByUsername(username) != null) {
            throw new BizException("该用户名已被占用");
        }

        CustomerEntity c = new CustomerEntity();
        c.setEmail(email);
        c.setUsername(username);
        c.setNickname(username);
        c.setPassword(passwordEncoder.encode(dto.getPassword()));
        c.setStatus(1);
        c.setLevel(1);

        try {
            customerMapper.insert(c);
        } catch (DuplicateKeyException e) {
            log.info("[注册] 并发冲突 email={} username={}", email, username);
            throw new BizException("该邮箱或用户名已被注册");
        }

        log.info("[注册] 成功 id={} email={}", c.getId(), email);
        emailCodeService.clearVerified(email);   // 通行证只服务这一轮注册,成功即失效
        return buildCustomerVO(c);
    }

    /* ==================== C 端:密码登录 ==================== */
    public LoginVO passwordLogin(LoginDTO dto, String clientIp) {
        String account = dto.getAccount().trim();

        loginAttemptService.checkIp(clientIp);
        loginAttemptService.assertNotLocked(account);

        CustomerEntity c = account.contains("@")
                ? findByEmail(account.toLowerCase(Locale.ROOT))
                : findByUsername(account);

        if (c == null) {
            loginAttemptService.onFail(account);
            throw new BizException("账号或密码错误");
        }
        if (!passwordEncoder.matches(dto.getPassword(), c.getPassword())) {
            loginAttemptService.onFail(account);
            throw new BizException("账号或密码错误");
        }

        // 状态检查必须在 onSuccess 之前:onSuccess 会清空失败计数,
        // 放在前面的话,被禁用的账号只要密码猜对一次就把计数清零 —— 攻击者可以拿禁用账号
        // 无限次试密码而永远不触发锁定,锁定机制对这类账号完全失效。
        // 放在密码校验之后则是必须的:不能让"账号是否被禁用"变成探测账号是否存在的旁路。
        if (c.getStatus() != null && c.getStatus() == 0) {
            throw new BizException("账号已被禁用");
        }

        loginAttemptService.onSuccess(account);

        c.setLastLoginTime(LocalDateTime.now());
        customerMapper.updateById(c);
        return buildCustomerVO(c);
    }

    /* ==================== MIS 端:账号密码登录 ==================== */
    public LoginVO adminLogin(String username, String password, String clientIp) {
        loginAttemptService.checkIp(clientIp);
        loginAttemptService.assertNotLocked("admin:" + username);

        SysUser u = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, username)
                .last("limit 1"));

        if (u == null || !passwordEncoder.matches(password, u.getPassword())) {
            loginAttemptService.onFail("admin:" + username);
            throw new BizException("用户名或密码错误");
        }

        // 状态检查必须在 onSuccess 之前,理由同 passwordLogin:
        // 否则停用账号每猜对一次密码就清空失败计数,锁定机制对它失效。
        if (u.getStatus() != null && u.getStatus() == 0) {
            throw new BizException("账号已停用");
        }

        loginAttemptService.onSuccess("admin:" + username);

        u.setLastLoginTime(LocalDateTime.now());
        sysUserMapper.updateById(u);

        String token = jwtUtil.create(u.getId(), u.getUsername(), "admin");
        // 登录时把角色与权限点一起发下去:前端拿它渲染菜单、控制按钮显隐。
        // 这只影响"看得见什么",真正的拦截在 PermissionInterceptor(每个请求都查)。
        List<String> roles = permissionService.rolesOf(u.getId());
        List<String> perms = permissionService.permsOf(u.getId()).stream().sorted().toList();
        log.info("[MIS登录] 成功 id={} username={} roles={} perms={}", u.getId(), u.getUsername(), roles, perms.size());
        return LoginVO.builder()
                .token(token)
                .user(LoginVO.UserInfo.builder()
                        .id(u.getId())
                        .name(u.getRealName())
                        .nickname(u.getRealName())
                        .phone(u.getPhone())
                        .email(u.getEmail())
                        .avatar(u.getAvatar())
                        .role("admin")
                        .roles(roles)
                        .permissions(perms)
                        .build())
                .build();
    }

    /* ==================== 内部方法 ==================== */

    private CustomerEntity findByEmail(String email) {
        return customerMapper.selectOne(Wrappers.<CustomerEntity>lambdaQuery()
                .eq(CustomerEntity::getEmail, email).last("limit 1"));
    }

    private CustomerEntity findByUsername(String username) {
        return customerMapper.selectOne(Wrappers.<CustomerEntity>lambdaQuery()
                .eq(CustomerEntity::getUsername, username).last("limit 1"));
    }

    private LoginVO buildCustomerVO(CustomerEntity c) {
        String subject = c.getEmail() != null ? c.getEmail() : c.getUsername();
        String token = jwtUtil.create(c.getId(), subject, "customer");
        return LoginVO.builder()
                .token(token)
                .user(LoginVO.UserInfo.builder()
                        .id(c.getId())
                        .name(pickDisplayName(c))
                        .nickname(c.getNickname())
                        .phone(c.getPhone())
                        .email(c.getEmail())
                        .avatar(c.getAvatar())
                        .role("customer")
                        .build())
                .build();
    }

    private String pickDisplayName(CustomerEntity c) {
        if (c.getRealName() != null && !c.getRealName().isBlank()) {
            return c.getRealName();
        }
        if (c.getNickname() != null && !c.getNickname().isBlank()) {
            return c.getNickname();
        }
        return c.getUsername();
    }
}