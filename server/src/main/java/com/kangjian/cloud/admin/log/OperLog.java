package com.kangjian.cloud.admin.log;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记"这个接口的调用要记进 sys_oper_log"。
 *
 * <p><b>为什么是注解而不是拦全部 /api/admin/**：</b>
 * 列表/详情这类读接口一次页面刷新就是好几次调用,全记进去日志表会被查询淹没,
 * 真正要追溯的"谁把这套餐价格改了"反而被埋掉。所以只显式标在写操作上,
 * 漏标的地方在 review 时看得见(方法上没有 @OperLog 就是没审计)。
 *
 * <p><b>title 留空是有意设计的:</b> 通用 CRUD 的三个写接口被 12 个业务域共用,
 * 写死"套餐管理"会把所有域的日志都记成套餐。留空后由切面按 URI 里的
 * {@code {domain}} 去 {@code AdminCrudRegistry} 反查 {@code label()},
 * 一个接口自动得到"套餐管理 / 门店管理 / 优惠券"等正确标题。
 *
 * <pre>
 *   // 通用 CRUD:标题自动推导
 *   &#64;OperLog(type = BusinessType.UPDATE)
 *   public R&lt;Map&lt;String, Object&gt;&gt; update(...)
 *
 *   // 专用接口:标题写死
 *   &#64;OperLog(title = "报告导出", type = BusinessType.OTHER, saveParams = false)
 * </pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OperLog {

    /** 模块标题,如"套餐管理";留空则按 URI 里的 domain 自动推导 */
    String title() default "";

    /** 操作类型 */
    BusinessType type() default BusinessType.OTHER;

    /**
     * 是否记录请求参数。
     * <p>文件上传、导出这类接口建议关掉:@RequestPart MultipartFile 序列化不了,
     * 记下来也只是一串无意义的字段名,文件名切面会单独记。
     */
    boolean saveParams() default true;
}
