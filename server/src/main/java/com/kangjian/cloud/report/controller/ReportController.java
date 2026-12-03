package com.kangjian.cloud.report.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.service.ReportFileService;
import com.kangjian.cloud.report.service.ReportQueryService;
import com.kangjian.cloud.report.vo.ReportDetailVO;
import com.kangjian.cloud.report.vo.ReportVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** C 端体检报告(需要登录) */
@Slf4j
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-报告")
public class ReportController {

    private final ReportQueryService reportQueryService;
    private final ReportFileService reportFileService;

    @Operation(summary = "我的报告列表")
    @GetMapping("/reports")
    public R<List<ReportVO>> list() {
        return R.ok(reportQueryService.list());
    }

    @Operation(summary = "报告详情(报告文件信息,不含检查项)")
    @GetMapping("/reports/{id}")
    public R<ReportDetailVO> detail(@PathVariable Long id) {
        return R.ok(reportQueryService.detail(id));
    }

    /**
     * 下载报告 —— 直接返回<b>体检机构出具的 PDF 原件</b>(管理端上传的那份)。
     *
     * <p>三条约束都在写响应头之前完成,出错时还能正常返回 JSON 业务错误:
     * <ul>
     *   <li>归属:只能下自己的(ReportQueryService#getOwnedReport 带 customer_id)</li>
     *   <li>有没有文件:没上传 → 「报告尚未上传,请联系体检机构」;文件丢了 → 明确提示重新上传</li>
     *   <li>文件名:Content-Disposition 用 filename*(RFC 5987)承载中文名,
     *       再加一个 ASCII 的 filename= 兜底;两者都用 URL 编码,避免非 ISO-8859-1 抛异常</li>
     * </ul>
     */
    @Operation(summary = "下载报告(PDF 原件)")
    @GetMapping("/reports/{id}/download")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        ReportEntity r = reportQueryService.getOwnedReport(id);
        // 未上传 / 文件丢失 → BizException,由 GlobalExceptionHandler 转成 {"code":400,"msg":"..."}
        Path path = reportFileService.requireFile(r);

        String name = ReportQueryService.fileName(r);
        if (!StringUtils.hasText(name)) {
            name = (StringUtils.hasText(r.getReportNo()) ? r.getReportNo() : "report") + ".pdf";
        }
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");

        response.setContentType("application/pdf");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"report-" + r.getId() + ".pdf\"; filename*=UTF-8''" + encoded);
        response.setContentLengthLong(Files.size(path));
        try (InputStream in = Files.newInputStream(path)) {
            in.transferTo(response.getOutputStream());
        }
        response.flushBuffer();
        log.info("[报告] 下载 PDF id={} reportNo={} customer={} file={}",
                id, r.getReportNo(), r.getCustomerId(), name);
    }
}
