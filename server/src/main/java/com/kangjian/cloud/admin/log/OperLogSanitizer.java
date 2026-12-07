package com.kangjian.cloud.admin.log;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 把方法入参整理成可入库的字符串:过滤 + 脱敏 + 截断。
 *
 * <p><b>三件事必须做,少一件日志表就会变成事故现场:</b>
 * <ol>
 *   <li><b>过滤</b>:请求/响应对象、输入输出流、MultipartFile 不能直接序列化 ——
 *       Jackson 碰上 HttpServletRequest 会去 get 一堆属性,轻则刷屏重则抛异常;
 *       文件只记"文件名(大小)"。</li>
 *   <li><b>脱敏</b>:登录、改密、改资料的接口把明文密码写进日志表,等于给所有
 *       有库权限的人发了一份密码清单。按字段名匹配,递归处理嵌套结构。</li>
 *   <li><b>截断</b>:params 是 TEXT,但一条日志塞进几十万字符的富文本会把日志表撑爆;
 *       4000 字符足够看出一单改了什么。</li>
 * </ol>
 *
 * <p>脱敏按<b>字段名</b>匹配而不是按位置,所以 {@code {"user":{"password":"x"}}}
 * 这种嵌套也能盖住;代价是字段名语义要靠谱(别把密码叫 {@code val})。
 */
public final class OperLogSanitizer {

    /** 匹配时统一转小写去掉下划线,所以这里写驼峰/下划线都行,不用两套 */
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwd", "pwd", "oldpassword", "newpassword", "confirmpassword",
            "token", "accesstoken", "refreshtoken",
            // 身份证是个人敏感信息,日志里只留掩码
            "idcard", "memberidcard", "idcardno",
            "phone", "mobile", "emailcode", "code",
            "secret", "privatekey", "appsecret");

    private static final String MASK = "***";

    /** params 入库上限:再长就是"日志比业务数据还大" */
    public static final int MAX_PARAMS = 4000;

    private OperLogSanitizer() {
    }

    /**
     * 入参 → JSON 字符串。
     *
     * @param args     方法原始入参
     * @param mapper   用项目里的 ObjectMapper(日期格式与接口返回一致)
     * @param saveBody false 时只记参数个数和类型(上传/导出接口用)
     */
    public static String toJson(Object[] args, ObjectMapper mapper, boolean saveBody) {
        if (args == null || args.length == 0) {
            return null;
        }
        List<Object> kept = new ArrayList<>(args.length);
        for (Object arg : args) {
            kept.add(describe(arg));
        }
        if (!saveBody) {
            return truncate("args=" + kept.size());
        }
        try {
            JsonNode tree = mapper.valueToTree(kept);
            mask(tree);
            return truncate(mapper.writeValueAsString(tree));
        } catch (Exception e) {
            // 序列化失败不能影响业务:退化成一条可读描述
            return truncate(kept.toString());
        }
    }

    /** 单个参数的"可序列化替身" */
    private static Object describe(Object arg) {
        if (arg == null) {
            return null;
        }
        if (arg instanceof ServletRequest || arg instanceof ServletResponse
                || arg instanceof InputStream || arg instanceof OutputStream) {
            return "<" + arg.getClass().getSimpleName() + ">";
        }
        if (arg instanceof MultipartFile file) {
            return "file:" + file.getOriginalFilename() + "(" + file.getSize() + "B)";
        }
        return arg;
    }

    /** 递归脱敏:对象按字段名,数组逐元素 */
    private static void mask(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            List<String> names = new ArrayList<>();
            obj.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                if (sensitive(name)) {
                    obj.set(name, TextNode.valueOf(MASK));
                } else {
                    mask(obj.get(name));
                }
            }
        } else if (node instanceof ArrayNode arr) {
            for (JsonNode child : arr) {
                mask(child);
            }
        }
    }

    /** password / old_password / oldPassword 都归一成 oldpassword 后比对 */
    private static boolean sensitive(String name) {
        return SENSITIVE_KEYS.contains(normalize(name));
    }

    private static String normalize(String name) {
        return name == null ? "" : name.replace("_", "").toLowerCase(Locale.ROOT);
    }

    /** 超长截断并标注原长度,排查时知道"不是只传了这么点" */
    static String truncate(String s) {
        if (s == null) {
            return null;
        }
        if (s.length() <= MAX_PARAMS) {
            return s;
        }
        return s.substring(0, MAX_PARAMS) + "…(truncated, total " + s.length() + " chars)";
    }

    /** errorMsg 是 varchar(2000),留 100 字符余量防止插入失败 */
    public static String truncateError(String s) {
        if (s == null) {
            return null;
        }
        return s.length() <= 1900 ? s : s.substring(0, 1900) + "…";
    }

    /** 暴露给单测:判断一个字段名是否属于敏感键 */
    public static boolean isSensitiveKey(String name) {
        return sensitive(name);
    }
}
