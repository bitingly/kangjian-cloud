package com.kangjian.cloud.admin.log;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kangjian.cloud.admin.registry.AdminCrudRegistry;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.security.UserContext;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 操作日志切面的行为测试。
 *
 * <p>重点不是"记了一条日志",而是三条容易写错的边界:
 * <ol>
 *   <li><b>失败也要记</b>:业务抛异常时日志必须落库(status=0),否则审计表里
 *       只剩成功的操作,反复失败的尝试反而查不到;</li>
 *   <li><b>标题自动推导</b>:通用 CRUD 三个接口被 12 个域共用,不能都记成同一个模块名;</li>
 *   <li><b>异常不能被切面吞掉</b>:记完日志要把原异常原样抛回去,前端才能拿到正确的业务错误。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class OperLogAspectTest {

    @Mock private OperLogService operLogService;
    @Mock private AdminCrudRegistry registry;
    @Mock private SysUserMapper sysUserMapper;
    @Mock private DeptMapper deptMapper;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks private OperLogAspect aspect;

    @AfterEach
    void cleanup() {
        UserContext.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("通用 CRUD 修改:标题按 domain 自动推导成「套餐管理」")
    void derivesTitleFromDomain() throws Throwable {
        prepareRequest("PUT", "/api/admin/package/12");
        UserContext.set(7L, "admin");

        AdminCrudHandler<?> handler = mock(AdminCrudHandler.class);
        when(handler.displayName()).thenReturn("套餐管理");
        given(registry.get("package")).willReturn((AdminCrudHandler) handler);

        Object result = aspect.around(joinPoint("updateWithAutoTitle", new Object[]{12L, Map.of("price", 199)}, "ok", null));

        assertThat(result).isEqualTo("ok");
        OperLogEntity logged = capture();
        assertThat(logged.getTitle()).isEqualTo("套餐管理");
        assertThat(logged.getBusinessType()).isEqualTo(BusinessType.UPDATE.code());
        assertThat(logged.getStatus()).isEqualTo(1);
        assertThat(logged.getOperId()).isEqualTo(7L);
        assertThat(logged.getRequestUri()).isEqualTo("/api/admin/package/12");
        assertThat(logged.getRequestMethod()).isEqualTo("PUT");
        assertThat(logged.getCostMs()).isNotNull();
    }

    @Test
    @DisplayName("业务抛异常时仍然记一条失败日志,并把原异常抛回去")
    void recordsFailureAndRethrows() throws Throwable {
        prepareRequest("DELETE", "/api/admin/store/3");
        UserContext.set(9L, "admin");

        AdminCrudHandler<?> handler = mock(AdminCrudHandler.class);
        when(handler.displayName()).thenReturn("门店管理");
        given(registry.get("store")).willReturn((AdminCrudHandler) handler);

        assertThatThrownBy(() -> aspect.around(
                joinPoint("updateWithAutoTitle", new Object[]{3L, null}, null, new BizException("门店下还有排期,不能删除"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不能删除");

        OperLogEntity logged = capture();
        assertThat(logged.getStatus()).isZero();
        assertThat(logged.getErrorMsg()).contains("不能删除");
        assertThat(logged.getTitle()).isEqualTo("门店管理");
    }

    @Test
    @DisplayName("注解写了 title 时不再查注册表(专用接口走这条)")
    void usesExplicitTitle() throws Throwable {
        prepareRequest("POST", "/api/admin/report/5/file");
        UserContext.set(1L, "admin");

        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn("报告.pdf");
        when(file.getSize()).thenReturn(512L);

        aspect.around(joinPoint("uploadWithFixedTitle", new Object[]{5L, file}, "ok", null));

        OperLogEntity logged = capture();
        assertThat(logged.getTitle()).isEqualTo("报告上传");
        // saveParams = false:只记文件名与大小,不把 MultipartFile 塞进 JSON
        assertThat(logged.getParams()).isEqualTo("file:报告.pdf(512B)");
    }

    @Test
    @DisplayName("没有登录上下文时也照记,operId 为空而不是整条日志丢掉")
    void recordsWithoutUser() throws Throwable {
        prepareRequest("POST", "/api/admin/checkin");
        // 不设置 UserContext:模拟回调/内部调用

        aspect.around(joinPoint("updateWithAutoTitle", new Object[]{1L, Map.of()}, "ok", null));

        OperLogEntity logged = capture();
        assertThat(logged.getOperId()).isNull();
        assertThat(logged.getStatus()).isEqualTo(1);
    }

    /* ==================== 脚手架 ==================== */

    private OperLogEntity capture() {
        ArgumentCaptor<OperLogEntity> captor = ArgumentCaptor.forClass(OperLogEntity.class);
        verify(operLogService).record(captor.capture());
        return captor.getValue();
    }

    private static void prepareRequest(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr("127.0.0.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** 用真实方法上的注解,而不是手搓一个假的 —— 注解匹配这条链路也一起验了 */
    private static ProceedingJoinPoint joinPoint(String methodName, Object[] args,
                                                 Object result, Throwable error) throws Throwable {
        Method method = Sample.class.getDeclaredMethod(methodName, Long.class, Object.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(method);
        when(signature.getDeclaringType()).thenReturn((Class) Sample.class);
        when(signature.getName()).thenReturn(methodName);

        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.getSignature()).thenReturn(signature);
        when(pjp.getArgs()).thenReturn(args);
        if (error != null) {
            when(pjp.proceed()).thenThrow(error);
        } else {
            when(pjp.proceed()).thenReturn(result);
        }
        return pjp;
    }

    /** 被切的样本方法:一个靠 domain 推导标题,一个写死标题且不记请求体 */
    static class Sample {

        @OperLog(type = BusinessType.UPDATE)
        public Object updateWithAutoTitle(Long id, Object body) {
            return body;
        }

        @OperLog(title = "报告上传", type = BusinessType.UPDATE, saveParams = false)
        public Object uploadWithFixedTitle(Long id, Object file) {
            return file;
        }
    }
}
