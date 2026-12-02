package com.kangjian.cloud.auth.controller;

import com.kangjian.cloud.auth.dto.LoginDTO;
import com.kangjian.cloud.auth.dto.RegisterDTO;
import com.kangjian.cloud.auth.dto.SendCodeDTO;
import com.kangjian.cloud.auth.service.AuthService;
import com.kangjian.cloud.auth.service.EmailCodeService;
import com.kangjian.cloud.auth.vo.LoginVO;
import com.kangjian.cloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** C 端认证(免登录,已在 WebMvcConfig 放行) */
@RestController
@RequestMapping("/api/c/auth")
@RequiredArgsConstructor
@Tag(name = "C端-认证", description = "发送验证码 / 注册 / 登录")
public class CAuthController {

    private final AuthService authService;
    private final EmailCodeService emailCodeService;

    /** 只在 dev 回显验证码;prod 强制 false */
    @Value("${kj.email-code.return-mock-code:false}")
    private boolean returnMockCode;

    @Operation(summary = "发送邮箱验证码")
    @PostMapping("/sms")
    public R<Map<String, Object>> sendCode(@Valid @RequestBody SendCodeDTO dto) {
        String email = dto.getEmail().trim().toLowerCase(Locale.ROOT);
        String code = emailCodeService.send(email);
        boolean mailed = emailCodeService.mailEnabled();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("tip", mailed ? "验证码已发送到邮箱,5 分钟内有效"
                : "验证码已生成(开发环境)");
        data.put("retryHint", "若 1 分钟内未收到,请检查垃圾邮件或重新获取");   // ← 新增
        if (returnMockCode && !mailed) {
            data.put("mockCode", code);
        }
        data.put("expireSeconds", 300);
        return R.ok(data);
    }

    @Operation(summary = "注册(成功后直接登录)")
    @PostMapping("/register")
    public R<LoginVO> register(@Valid @RequestBody RegisterDTO dto) {
        return R.ok(authService.register(dto));
    }

    @Operation(summary = "登录(邮箱或用户名 + 密码)")
    @PostMapping("/login")
    public R<LoginVO> login(@Valid @RequestBody LoginDTO dto, HttpServletRequest request) {
        return R.ok(authService.passwordLogin(dto, clientIp(request)));
    }

    private String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}