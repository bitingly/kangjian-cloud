package com.kangjian.cloud.admin.controller;

import com.kangjian.cloud.admin.log.BusinessType;
import com.kangjian.cloud.admin.log.OperLog;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.payment.reconcile.ReconcileService;
import com.kangjian.cloud.payment.reconcile.ReconcileSummary;
import com.kangjian.cloud.payment.reconcile.entity.ReconcileDiffEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * MIS 对账运维接口。
 *
 * <p>定时任务每天凌晨 3 点自动跑,为什么还要手动接口:
 * <ul>
 *   <li>发现差异后改完数据,需要<b>重跑</b>确认是否真的修好了 —— 自动任务要等明天</li>
 *   <li>某天任务因为应用重启/Redis 抖动没跑成,需要<b>补跑</b></li>
 *   <li>值班的人要<b>看</b>差异列表并逐条处理,不能去翻日志</li>
 * </ul>
 * 企业里任何定时任务都配一个手动触发入口,否则出问题只能等下一个周期。
 *
 * <p>在 /api/admin/** 下,由 AuthInterceptor 校验 role=admin —— 对账能看到全站资金数据,必须是管理员。
 */
@RestController
@RequestMapping("/api/admin/reconcile")
@RequiredArgsConstructor
@Tag(name = "MIS-对账运维")
public class AdminReconcileController {

    private final ReconcileService reconcileService;

    /**
     * 手动触发对账。
     *
     * <p>不传 billDate 默认对昨天(T+1)。
     * 重跑是安全的:同一业务日、同一类型、同一单号的差异已经记过就跳过,不会重复插入。
     */
    @Operation(summary = "手动触发对账")
    @OperLog(title = "对账", type = BusinessType.OTHER)
    @PostMapping("/run")
    public R<ReconcileSummary> run(@RequestParam(required = false) String billDate) {
        LocalDate date = parseDate(billDate, LocalDate.now().minusDays(1));
        return R.ok(reconcileService.run(date));
    }

    /**
     * 查询对账差异。
     *
     * @param billDate 业务日,不传查全部
     * @param status   0待处理 1已确认 2已忽略,不传查全部
     */
    @Operation(summary = "查询对账差异")
    @GetMapping("/diffs")
    public R<List<ReconcileDiffEntity>> diffs(@RequestParam(required = false) String billDate,
                                              @RequestParam(required = false) Integer status) {
        return R.ok(reconcileService.listDiffs(parseDate(billDate, null), status));
    }

    /**
     * 解析日期参数。
     * 格式错就抛业务异常而不是 500 —— 运维手抖输错日期,给一句人话比给堆栈有用。
     */
    private LocalDate parseDate(String text, LocalDate fallback) {
        if (!StringUtils.hasText(text)) {
            return fallback;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw new BizException("billDate 格式应为 yyyy-MM-dd,当前值:" + text);
        }
    }
}
