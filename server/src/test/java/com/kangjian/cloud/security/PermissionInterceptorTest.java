package com.kangjian.cloud.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 接口级权限拦截器的单元测试。
 *
 * <p>重点不是"有权限能过",而是<b>权限点推导对不对</b>:
 * 路径 → 域 → 读/写 的规则写错一个,就会出现"删除接口只要求了读权限"这种漏洞。
 * 所以下面每个用例都在断言"到底要求了哪个权限点",而不只是断言 true/false。
 */
class PermissionInterceptorTest {

    private static final Long USER_ID = 46L;

    private PermissionService permissionService;
    private PermissionInterceptor interceptor;

    @BeforeEach
    void setUp() {
        permissionService = mock(PermissionService.class);
        interceptor = new PermissionInterceptor(permissionService);
        UserContext.set(USER_ID, "admin");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("查询接口要求读权限:GET /api/admin/package → admin:package:read")
    void getRequiresReadPerm() throws Exception {
        given(permissionService.has(USER_ID, "admin:package:read")).willReturn(true);

        assertThat(interceptor.preHandle(req("GET", "/api/admin/package"), new MockHttpServletResponse(), new Object()))
                .isTrue();
        verify(permissionService).has(USER_ID, "admin:package:read");
    }

    @Test
    @DisplayName("删除接口要求写权限:没写权限时 403,且提示里带权限点")
    void deleteRequiresWritePerm() throws Exception {
        given(permissionService.has(USER_ID, "admin:package:write")).willReturn(false);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(req("DELETE", "/api/admin/package/12"), response, new Object());

        assertThat(allowed).isFalse();
        assertThat(response.getContentAsString()).contains("\"code\":403").contains("admin:package:write");
    }

    @Test
    @DisplayName("详情与编辑路径同样落到所属域:PUT /api/admin/coupon/3 → admin:coupon:write")
    void putOnDetailRequiresWritePerm() throws Exception {
        given(permissionService.has(USER_ID, "admin:coupon:write")).willReturn(true);

        interceptor.preHandle(req("PUT", "/api/admin/coupon/3"), new MockHttpServletResponse(), new Object());

        verify(permissionService).has(USER_ID, "admin:coupon:write");
    }

    @Test
    @DisplayName("现场操作按动作分读写:GET /queue 要读,POST /queue/call 要写,POST /checkin 要写")
    void opsEndpointsUseOwnDomain() throws Exception {
        given(permissionService.has(any(), anyString())).willReturn(true);

        interceptor.preHandle(req("GET", "/api/admin/queue"), new MockHttpServletResponse(), new Object());
        interceptor.preHandle(req("POST", "/api/admin/queue/call"), new MockHttpServletResponse(), new Object());
        interceptor.preHandle(req("POST", "/api/admin/checkin"), new MockHttpServletResponse(), new Object());

        verify(permissionService).has(USER_ID, "admin:queue:read");
        verify(permissionService).has(USER_ID, "admin:queue:write");
        verify(permissionService).has(USER_ID, "admin:checkin:write");
    }

    @Test
    @DisplayName("登录接口不参与权限校验:此时还没有登录用户")
    void authEndpointsAreExcluded() throws Exception {
        assertThat(interceptor.preHandle(req("POST", "/api/admin/auth/login"), new MockHttpServletResponse(), new Object()))
                .isTrue();
        verify(permissionService, never()).has(any(), anyString());
    }

    @Test
    @DisplayName("C 端接口不归本拦截器管")
    void customerApiIsIgnored() throws Exception {
        assertThat(interceptor.preHandle(req("POST", "/api/c/orders"), new MockHttpServletResponse(), new Object()))
                .isTrue();
        verify(permissionService, never()).has(any(), anyString());
    }

    @Test
    @DisplayName("未登记权限点的域:放行并留 warn,避免新接口一上线就 403")
    void unregisteredDomainFailsOpen() throws Exception {
        assertThat(interceptor.preHandle(req("GET", "/api/admin/something-new"), new MockHttpServletResponse(), new Object()))
                .isTrue();
        verify(permissionService, never()).has(any(), anyString());
    }

    private static MockHttpServletRequest req(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRequestURI(uri);
        return request;
    }
}
