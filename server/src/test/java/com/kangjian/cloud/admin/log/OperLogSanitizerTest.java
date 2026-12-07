package com.kangjian.cloud.admin.log;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 参数脱敏 / 过滤 / 截断的单元测试。
 *
 * <p>这组断言防的是"日志表变泄密表":登录、改密、改资料三个接口的请求体里
 * 都有明文密码,一旦原样落库,任何能连库的人都能拿到全站弱口令。
 */
class OperLogSanitizerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("顶层密码字段被替换成 ***")
    void masksTopLevelPassword() {
        String json = OperLogSanitizer.toJson(
                new Object[]{Map.of("username", "admin", "password", "123456")}, mapper, true);

        assertThat(json).contains("\"username\":\"admin\"");
        assertThat(json).contains("\"password\":\"***\"");
        assertThat(json).doesNotContain("123456");
    }

    @Test
    @DisplayName("嵌套结构里的密码、下划线写法的旧密码同样被替换")
    void masksNestedAndSnakeCase() throws Exception {
        Map<String, Object> body = Map.of(
                "user", Map.of("password", "topsecret", "nickname", "老王"),
                "old_password", "old123",
                "newPassword", "new456");

        String json = OperLogSanitizer.toJson(new Object[]{body}, mapper, true);
        JsonNode node = mapper.readTree(json);

        assertThat(node.at("/0/user/password").asText()).isEqualTo("***");
        assertThat(node.at("/0/user/nickname").asText()).isEqualTo("老王");
        assertThat(node.at("/0/old_password").asText()).isEqualTo("***");
        assertThat(node.at("/0/newPassword").asText()).isEqualTo("***");
        assertThat(json).doesNotContain("topsecret").doesNotContain("old123").doesNotContain("new456");
    }

    @Test
    @DisplayName("身份证与手机号属于敏感信息,日志里只留 ***")
    void masksIdCardAndPhone() throws Exception {
        Map<String, Object> body = Map.of(
                "memberIdCard", "110101199001011234",
                "phone", "13800138000");

        JsonNode node = mapper.readTree(OperLogSanitizer.toJson(new Object[]{body}, mapper, true));

        assertThat(node.at("/0/memberIdCard").asText()).isEqualTo("***");
        assertThat(node.at("/0/phone").asText()).isEqualTo("***");
    }

    @Test
    @DisplayName("数组里的每个元素都要脱敏,不能只看第一层")
    void masksInsideArray() {
        Map<String, Object> body = Map.of("members", java.util.List.of(
                Map.of("name", "张三", "password", "p1"),
                Map.of("name", "李四", "password", "p2")));

        String json = OperLogSanitizer.toJson(new Object[]{body}, mapper, true);

        assertThat(json).doesNotContain("\"p1\"").doesNotContain("\"p2\"");
        assertThat(json).contains("\"name\":\"张三\"");
    }

    @Test
    @DisplayName("MultipartFile 只记文件名和大小,不尝试序列化文件内容")
    void describesMultipartFile() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn("张三-体检报告.pdf");
        when(file.getSize()).thenReturn(2048L);

        String json = OperLogSanitizer.toJson(new Object[]{1L, file}, mapper, true);

        assertThat(json).contains("file:张三-体检报告.pdf(2048B)");
    }

    @Test
    @DisplayName("请求/响应对象不序列化,只留类型名")
    void skipsServletRequest() {
        String json = OperLogSanitizer.toJson(new Object[]{new MockHttpServletRequest()}, mapper, true);

        assertThat(json).contains("MockHttpServletRequest");
        // 关键:没有把 servlet 的一堆属性 get 出来铺满日志
        assertThat(json.length()).isLessThan(200);
    }

    @Test
    @DisplayName("超长参数被截断并标注原始长度")
    void truncatesLongParams() {
        String big = "a".repeat(OperLogSanitizer.MAX_PARAMS + 500);

        String json = OperLogSanitizer.toJson(new Object[]{big}, mapper, true);

        assertThat(json.length()).isLessThan(OperLogSanitizer.MAX_PARAMS + 200);
        assertThat(json).contains("truncated");
        assertThat(json).contains("total");
    }

    @Test
    @DisplayName("saveParams=false 时不写请求体,只留参数个数")
    void skipsBodyWhenDisabled() {
        String json = OperLogSanitizer.toJson(
                new Object[]{Map.of("a", 1)}, mapper, false);

        assertThat(json).isEqualTo("args=1");
    }

    @Test
    @DisplayName("敏感键判定:驼峰与下划线都归一,普通字段不误伤")
    void sensitiveKeyDetection() {
        assertThat(OperLogSanitizer.isSensitiveKey("password")).isTrue();
        assertThat(OperLogSanitizer.isSensitiveKey("old_password")).isTrue();
        assertThat(OperLogSanitizer.isSensitiveKey("newPassword")).isTrue();
        assertThat(OperLogSanitizer.isSensitiveKey("IDCARD")).isTrue();

        assertThat(OperLogSanitizer.isSensitiveKey("packageName")).isFalse();
        assertThat(OperLogSanitizer.isSensitiveKey("price")).isFalse();
        // 只是名字里带 code 的业务字段不能被当成验证码打码
        assertThat(OperLogSanitizer.isSensitiveKey("itemCode")).isFalse();
    }
}
