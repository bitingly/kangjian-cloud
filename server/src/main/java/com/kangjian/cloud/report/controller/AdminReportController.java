package com.kangjian.cloud.report.controller;

import com.kangjian.cloud.admin.registry.AdminCrudRegistry;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.service.ReportFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * MIS 管理端 · 报告上传。
 *
 * <p>报告列表 / 详情仍在通用 CRUD 里(domain = report):
 * <pre>
 *   GET  /api/admin/report?page&amp;size&amp;keyword&amp;status   → { total, list }
 *   GET  /api/admin/report/{id}                          → 报告详情
 * </pre>
 * 只有「上传文件」是专用接口,因为通用 CRUD 走 JSON,传不了 multipart。
 * 报告的增 / 改 / 删在 {@code AdminReportHandler#readonly()} 里被拒绝(400)——
 * 报告号、体检人都是体检流程产生的,不允许手工造。
 */
@Slf4j
@RestController
@RequestMapping("/api/admin/report")
@RequiredArgsConstructor
@Tag(name = "MIS-报告上传", description = "上传 / 重新上传体检机构出具的 PDF 报告原件")
public class AdminReportController {

    private final ReportFileService reportFileService;
    private final AdminCrudRegistry registry;

    /**
     * 上传 / 重新上传报告 PDF。
     *
     * @param id   app_report.id
     * @param file 表单参数名固定为 file,只收 application/pdf,≤ 20MB
     * @return 上传后的报告行(字段与列表一致,前端可直接刷新用)
     */
    @Operation(summary = "上传报告 PDF(multipart,参数名 file)")
    @PostMapping("/{id}/file")
    public R<Map<String, Object>> upload(@PathVariable Long id,
                                         @RequestPart("file") MultipartFile file) {
        ReportEntity report = reportFileService.upload(id, file);
        log.info("[MIS报告] 上传完成 id={} reportNo={} oper={}",
                report.getId(), report.getReportNo(), report.getUploadedBy());
        // 复用列表的字段映射:上传完前端要的 fileName / fileSize / uploadedTime / status 都在这里
        return R.ok(registry.get("report").detail(report.getId()));
    }
}
