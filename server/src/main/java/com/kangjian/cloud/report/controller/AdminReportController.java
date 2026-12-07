package com.kangjian.cloud.report.controller;

import com.kangjian.cloud.admin.log.BusinessType;
import com.kangjian.cloud.admin.log.OperLog;
import com.kangjian.cloud.common.ratelimit.RateLimit;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.report.dto.ReportAuditDTO;
import com.kangjian.cloud.report.dto.ReportFillDTO;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.report.service.ReportExportService;
import com.kangjian.cloud.report.service.ReportFillService;
import com.kangjian.cloud.report.vo.ReportFillVO;
import com.kangjian.cloud.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * MIS 管理端 · 体检报告(录入 / 审核 / 导出)。
 *
 * <p>列表 / 详情走通用 CRUD(domain = report):
 * <pre>
 *   GET  /api/admin/report?page&amp;size&amp;keyword&amp;status   → { total, list }
 *   GET  /api/admin/report/{id}                          → 报告详情
 * </pre>
 * 这里只放通用 CRUD 表达不了的三件事:录入、审核、导出。
 *
 * <p>报告的增 / 改 / 删在 {@code AdminReportHandler#readonly()} 里被拒绝(400)——
 * 报告号、体检人都是体检流程产生的,不允许手工造。
 *
 * <p>PDF 原件上传 / 下载已下线:报告内容由医生逐项录入,审核后生成结构化结果,
 * 客户端看到的就是这份结果本身,不再有"等机构出 PDF、再由管理端传上来"的第二条链路。
 */
@Slf4j
@RestController
@RequestMapping("/api/admin/report")
@RequiredArgsConstructor
@Tag(name = "MIS-报告管理", description = "体检报告录入 / 审核 / 导出")
public class AdminReportController {

    private final ReportFillService reportFillService;
    private final ReportExportService reportExportService;
    private final ReportMapper reportMapper;

    @Operation(summary = "录入清单:套餐该查的项 + 已填结果")
    @GetMapping("/{id}/fill")
    public R<ReportFillVO> fillList(@PathVariable Long id) {
        return R.ok(reportFillService.fillList(id));
    }

    @Operation(summary = "保存录入结果(全量覆盖)")
    @OperLog(title = "报告录入", type = BusinessType.UPDATE)
    @PutMapping("/{id}/fill")
    public R<ReportFillVO> saveFill(@PathVariable Long id,
                                    @Valid @RequestBody ReportFillDTO dto) {
        return R.ok(reportFillService.save(id, dto));
    }

    @Operation(summary = "审核出报告(审核后锁定)")
    @OperLog(title = "报告审核", type = BusinessType.UPDATE)
    @PostMapping("/{id}/audit")
    public R<ReportFillVO> audit(@PathVariable Long id,
                                 @Valid @RequestBody ReportAuditDTO dto) {
        return R.ok(reportFillService.audit(id, dto, UserContext.getUserId()));
    }

    /**
     * 导出 xlsx(结构化报告)。
     *
     * <p>只导出已审核的报告;导出是全站共享的下游资源(GLOBAL 维度),
     * 一次导出要跑 POI 写几万个单元格,给它单独一个较宽松但有限的配额。
     */
    @Operation(summary = "导出结构化报告(xlsx)")
    @OperLog(title = "报告导出", type = BusinessType.OTHER, saveParams = false)
    @RateLimit(key = "report:export", permits = 20, window = 60,
            dimension = com.kangjian.cloud.common.ratelimit.RateLimitDimension.GLOBAL)
    @GetMapping("/{id}/export")
    public void export(@PathVariable Long id, HttpServletResponse response) throws IOException {
        ReportEntity report = reportMapper.selectById(id);
        ReportExportService.ExportFile file = reportExportService.export(report);

        String encoded = URLEncoder.encode(file.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"report-" + id + ".xlsx\"; filename*=UTF-8''" + encoded);
        response.setContentLengthLong(file.content().length);
        response.getOutputStream().write(file.content());
        response.flushBuffer();
        log.info("[MIS报告] 导出 xlsx id={} reportNo={} oper={}", id, report.getReportNo(), UserContext.getUserId());
    }
}
