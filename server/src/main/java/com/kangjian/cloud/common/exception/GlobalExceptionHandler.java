package com.kangjian.cloud.common.exception;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.common.result.RCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** ① 业务异常(你自己 throw 的) */
    @ExceptionHandler(BizException.class)
    public R<Void> handleBiz(BizException e) {
        // msg 为空时抛兜底文案 —— 以前会把 {"code":400,"msg":null} 甩给前端,
        //   前端 body.msg || '请求失败' 只能弹"请求失败",排查时什么都看不到。
        // code 用异常自己带的(BizException(String) 仍然是 400,已有接口的返回码不变)
        String msg = StringUtils.hasText(e.getMessage()) ? e.getMessage() : BizException.DEFAULT_MSG;
        log.warn("业务异常: code={} msg={}", e.getCode(), msg);
        return R.fail(e.getCode(), msg);
    }

    /** ② 参数校验失败(@Valid) */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public R<Void> handleValid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        return R.fail(RCode.BAD_REQUEST.getCode(), msg);
    }

    /** ③ 表单绑定失败 */
    @ExceptionHandler(BindException.class)
    public R<Void> handleBind(BindException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        return R.fail(RCode.BAD_REQUEST.getCode(), msg);
    }


    /** ④ 兜底:任何没被上面接住的异常 */
    @ExceptionHandler(Exception.class)
    public R<Void> handleException(Exception e) {
        log.error("系统异常", e);   // 完整堆栈只进日志
        return R.fail(RCode.INTERNAL_ERROR.getCode(), "服务器开小差了,请稍后再试");
    }
    /** ⑤ 缺少必填参数 —— 兜底:技术细节进日志,人话返回前端 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public R<Void> handleMissingParam(MissingServletRequestParameterException e) {
        log.warn("缺少请求参数: {}", e.getParameterName());   // ← 开发看
        return R.fail(RCode.BAD_REQUEST.getCode(), "请求参数不完整,请刷新页面后重试");      // ← 用户看
    }

    /** ⑤-b 缺少上传文件(multipart 里没有 file 这一项) */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public R<Void> handleMissingPart(MissingServletRequestPartException e) {
        log.warn("缺少上传文件: part={}", e.getRequestPartName());                        // ← 开发看
        return R.fail(RCode.BAD_REQUEST.getCode(), "请选择要上传的文件");                    // ← 用户看
    }

    /** ⑥ 参数格式错误(如 date=2026-13-99) */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public R<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("参数格式错误: {} = {}", e.getName(), e.getValue());                     // ← 开发看
        return R.fail(RCode.BAD_REQUEST.getCode(), "填写的信息格式不正确,请检查后重试");    // ← 用户看
    }

    /** ⑦ 接口不存在 —— 用户不该看到"404 路由"这种词 */
    @ExceptionHandler(NoResourceFoundException.class)
    public R<Void> handleNoResource(NoResourceFoundException e) {
        log.warn("接口不存在: {}", e.getResourcePath());                                  // ← 开发看
        return R.fail(RCode.NOT_FOUND.getCode(), "该功能暂未开放,请稍后再试");                                   // ← 用户看
    }

    /**
     * ⑧ 并发撞唯一索引(uk_customer_email/uk_customer_username、uk_order_customer_idem、
     *    uk_checkin_appt、uk_refund_no、uk_order_no/uk_pay_no...)
     *    必须排在兜底 Exception 之前被选中:这是"重试就好"的业务冲突,不是系统故障,
     *    别让用户看到 500"服务器开小差了"。完整的 SQL 约束信息只进日志。
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public R<Void> handleDuplicateKey(DuplicateKeyException e) {
        log.warn("唯一索引冲突: {}", e.getMessage());                                     // ← 开发看
        return R.fail(RCode.BAD_REQUEST.getCode(), "操作太快了,请稍后重试");               // ← 用户看
    }

    /**
     * ⑨ 上传文件超过 Spring multipart 的硬上限(application.yml 里 25MB)。
     *   业务上限(20MB)由 ReportFileService 自己校验并给出更准确的提示;
     *   走到这里说明连 Tomcat 那关都没过,不能再让用户看到 500"服务器开小差了"。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public R<Void> handleMaxUpload(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过 multipart 上限: {}", e.getMessage());                      // ← 开发看
        return R.fail(RCode.BAD_REQUEST.getCode(), "上传的文件太大,请压缩到 20MB 以内再试"); // ← 用户看
    }
}