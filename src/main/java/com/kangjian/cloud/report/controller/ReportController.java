package com.kangjian.cloud.report.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.report.entity.ReportEntity;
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
import java.nio.charset.StandardCharsets;
import java.util.List;

/** C 端体检报告(需要登录) */
@Slf4j
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-报告")
public class ReportController {

    private final ReportQueryService reportQueryService;

    @Operation(summary = "我的报告列表")
    @GetMapping("/reports")
    public R<List<ReportVO>> list() {
        return R.ok(reportQueryService.list());
    }

    @Operation(summary = "报告详情(含检查项)")
    @GetMapping("/reports/{id}")
    public R<ReportDetailVO> detail(@PathVariable Long id) {
        return R.ok(reportQueryService.detail(id));
    }

    /**
     * 下载报告。
     * ★ 目前是简化实现:返回一份纯文本的报告摘要(真实项目应该是 PDF/docx 文件流)
     * ★ 仍然做了两件事:归属校验(只能下自己的)+ 状态校验(没生成完不让下)
     */
    @Operation(summary = "下载报告")
    @GetMapping("/reports/{id}/download")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        ReportEntity r = reportQueryService.getOwnedReport(id);
        String content = "康检云 · 体检报告\n"
                + "报告编号:" + r.getReportNo() + "\n"
                + "生成时间:" + (r.getGeneratedTime() == null ? "—" : r.getGeneratedTime().toString()) + "\n"
                + "\n(示例文件:正式项目此处返回 PDF 报告流)\n";
        String name = r.getReportNo() + ".txt";
        response.setContentType("text/plain;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + name + "\"");
        response.getOutputStream().write(content.getBytes(StandardCharsets.UTF_8));
        response.flushBuffer();
        log.info("[报告] 下载 id={} reportNo={} customer={}", id, r.getReportNo(), r.getCustomerId());
    }
}