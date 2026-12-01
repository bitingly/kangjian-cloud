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
import java.net.URLEncoder;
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
     *
     * ★ P1-9 统一口径:这里是【UTF-8 纯文本(.txt)的演示版导出】,不是 PDF、也不是 docx。
     *   文件名、Content-Type、前端按钮文案三处必须一致(以前分别是 .pdf / .txt / "docx")。
     *
     * ★ 仍然做了两件事:归属校验(只能下自己的)+ 状态校验(没生成完不让下)
     */
    @Operation(summary = "下载报告(UTF-8 纯文本,.txt 演示版导出)")
    @GetMapping("/reports/{id}/download")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        ReportEntity r = reportQueryService.getOwnedReport(id);
        String content = "康检云 · 体检报告\n"
                + "报告编号:" + r.getReportNo() + "\n"
                + "生成时间:" + (r.getGeneratedTime() == null ? "—" : r.getGeneratedTime().toString()) + "\n"
                + "\n(本文件为演示版导出:纯文本 .txt。正式项目在此返回 PDF 报告流。)\n";
        // ★ 文件名和实际内容必须一致:.txt / text/plain
        String name = ReportQueryService.fileName(r);
        // ★ 走 URLEncoder:reportNo 现在是纯英文数字,但一旦换成中文名,
        //   直接拼进 header 会乱码甚至抛 IllegalArgumentException(非 ISO-8859-1)
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("text/plain;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + encoded + "\"");
        response.getOutputStream().write(content.getBytes(StandardCharsets.UTF_8));
        response.flushBuffer();
        log.info("[报告] 下载 id={} reportNo={} customer={}", id, r.getReportNo(), r.getCustomerId());
    }
}