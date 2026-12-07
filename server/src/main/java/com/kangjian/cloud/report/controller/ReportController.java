package com.kangjian.cloud.report.controller;

import com.kangjian.cloud.common.ratelimit.RateLimit;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.service.ReportExportService;
import com.kangjian.cloud.report.service.ReportQueryService;
import com.kangjian.cloud.report.vo.ReportDetailVO;
import com.kangjian.cloud.report.vo.ReportVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * C 端体检报告(需要登录)。
 *
 * <p>报告只有一种形态:医生逐项录入、审核后生成的结构化结果。
 * 页面直接展示明细与结论,需要留档时导出 xlsx —— 不再有 PDF 原件下载。
 */
@Slf4j
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-报告")
public class ReportController {

    private final ReportQueryService reportQueryService;
    private final ReportExportService reportExportService;

    @Operation(summary = "我的报告列表")
    @GetMapping("/reports")
    public R<List<ReportVO>> list() {
        return R.ok(reportQueryService.list());
    }

    @Operation(summary = "报告详情(检查项明细 + 结论)")
    @GetMapping("/reports/{id}")
    public R<ReportDetailVO> detail(@PathVariable Long id) {
        return R.ok(reportQueryService.detail(id));
    }

    /**
     * 下载结构化报告(xlsx)。
     *
     * <p>归属校验走 {@code getOwnedReport}(带 customer_id),审核条件由
     * {@code ReportExportService} 把关 —— 未审核的报告导不出去,前端也拿不到半成品。
     */
    @Operation(summary = "下载结构化报告(xlsx)")
    @RateLimit(key = "report:export:c", permits = 10, window = 60)
    @GetMapping("/reports/{id}/export")
    public void exportExcel(@PathVariable Long id, HttpServletResponse response) throws IOException {
        ReportEntity r = reportQueryService.getOwnedReport(id);
        ReportExportService.ExportFile file = reportExportService.export(r);

        String encoded = URLEncoder.encode(file.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"report-" + id + ".xlsx\"; filename*=UTF-8''" + encoded);
        response.setContentLengthLong(file.content().length);
        response.getOutputStream().write(file.content());
        response.flushBuffer();
        log.info("[报告] 下载 xlsx id={} reportNo={} customer={}", id, r.getReportNo(), r.getCustomerId());
    }
}
