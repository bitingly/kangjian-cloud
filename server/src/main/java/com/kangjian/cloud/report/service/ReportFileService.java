package com.kangjian.cloud.report.service;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.config.ReportStorageProperties;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * 报告 PDF 文件的落盘与读取。
 *
 * <p>报告不再由系统生成 —— 体检机构出 PDF,管理员在 MIS 页面上传,用户端下载原件。
 * 本服务只做三件事:
 * <ol>
 *   <li>校验(扩展名 .pdf + content-type application/pdf + 文件头 %PDF- + 大小上限)</li>
 *   <li>落盘(磁盘名用 reportNo + 时间戳,<b>绝不用用户传的文件名</b>,防路径穿越)</li>
 *   <li>把元数据写回 app_report(file_path/file_name/file_size/uploaded_by/uploaded_time,status=2)</li>
 * </ol>
 *
 * <p>app_report.file_path 存的是<b>相对 kj.report.upload-dir 的文件名</b>:
 * 换服务器 / 换挂载目录时只要改配置,不用改库;下载前仍会做一次 normalize + startsWith 校验,
 * 库里即使存了 ../ 或绝对路径也会被拦下来。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportFileService {

    private static final String PDF_CONTENT_TYPE = "application/pdf";
    private static final String PDF_SUFFIX = ".pdf";

    /** 磁盘名时间戳:毫秒级,同一份报告连续重传也不会互相覆盖(旧文件先删) */
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    /** file_name 是 varchar(255),这里留余量 */
    private static final int MAX_NAME_LENGTH = 200;

    /** PDF 文件头:标准的 PDF 一定以 %PDF- 开头 */
    private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F', '-'};

    private final ReportMapper reportMapper;
    private final ReportStorageProperties storage;

    /* ==================== 上传 ==================== */

    /**
     * 上传 / 重新上传报告 PDF。
     * 重复上传的语义是「覆盖」:先删旧文件,再写新文件,最后更新同一行记录。
     *
     * @param reportId app_report.id
     * @param file     表单里参数名为 file 的文件
     * @return 更新后的报告(前端拿到最新的 fileName / fileSize / uploadedTime)
     */
    @Transactional(rollbackFor = Exception.class)
    public ReportEntity upload(Long reportId, MultipartFile file) {
        if (reportId == null) {
            throw new BizException("报告 ID 不能为空");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException("请选择要上传的 PDF 报告文件");
        }

        // ① 报告必须存在:绝不凭空造一条报告,也不允许挂到别人的报告上
        ReportEntity report = reportMapper.selectById(reportId);
        if (report == null) {
            throw new BizException(404, "报告不存在或已删除");
        }

        // ② 双校验:扩展名 + content-type(都没问题再看文件头,防止只改扩展名)
        String originalName = displayName(file.getOriginalFilename(), report.getReportNo());
        checkContentType(originalName, file.getContentType());
        checkSize(file.getSize());
        checkPdfMagic(file);

        // ③ 落盘:文件名由后端生成,和用户上传的名字无关
        Path dir = uploadDir();
        String diskName = diskName(report);
        Path target = resolveIn(dir, diskName);
        try {
            Files.createDirectories(dir);
            // 重复上传:旧文件先删(新名字带时间戳,不删会留孤儿文件)
            if (StringUtils.hasText(report.getFilePath())) {
                deleteQuietly(report.getFilePath());
            }
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("[报告] 保存上传文件失败 reportId={} dir={}", reportId, dir, e);
            throw new BizException("报告文件保存失败,请稍后重试");
        }

        // ④ 落库:文件元数据 + status=2(已上传)
        LocalDateTime now = LocalDateTime.now();
        ReportEntity update = new ReportEntity();
        update.setId(report.getId());
        update.setFilePath(diskName);
        update.setFileName(originalName);
        update.setFileSize(file.getSize());
        update.setUploadedBy(UserContext.getUserId());
        update.setUploadedTime(now);
        update.setStatus(2);
        update.setGeneratedTime(now);
        reportMapper.updateById(update);

        log.info("[报告] 上传成功 reportId={} reportNo={} file={} size={}B oper={}",
                reportId, report.getReportNo(), diskName, file.getSize(), UserContext.getUserId());
        return reportMapper.selectById(reportId);
    }

    /* ==================== 读取 + 删除 ==================== */

    /**
     * 下载用:把 file_path 解析成真实文件。
     * 没上传 / 文件被删 / 路径非法都给明确的业务异常(而不是 500 或空响应)。
     */
    public Path requireFile(ReportEntity report) {
        if (report == null || !StringUtils.hasText(report.getFilePath())) {
            throw new BizException("报告尚未上传,请联系体检机构");
        }
        Path dir = uploadDir();
        Path path;
        try {
            path = resolveIn(dir, report.getFilePath());
        } catch (BizException e) {
            log.warn("[报告] file_path 非法 reportId={} filePath={}", report.getId(), report.getFilePath());
            throw new BizException("报告文件路径异常,请联系体检机构重新上传");
        }
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            log.warn("[报告] 文件缺失 reportId={} filePath={} resolved={}", report.getId(), report.getFilePath(), path);
            throw new BizException("报告文件不存在或已损坏,请联系体检机构重新上传");
        }
        return path;
    }

    /**
     * 上传目录(绝对化 + normalize)。
     * 相对路径按服务启动目录解析,和 kj.report.upload-dir 的写法一致。
     */
    public Path uploadDir() {
        return Paths.get(storage.getUploadDir()).toAbsolutePath().normalize();
    }

    /** 删文件:失败只记日志 —— 旧文件删不掉不该让整次上传回滚 */
    private void deleteQuietly(String relativePath) {
        try {
            Files.deleteIfExists(resolveIn(uploadDir(), relativePath));
        } catch (Exception e) {
            log.warn("[报告] 删除旧文件失败 file={}: {}", relativePath, e.getMessage());
        }
    }

    /* ==================== 校验 ==================== */

    /**
     * 原始文件名 → 可展示的名字。
     * 只取最后一段(去掉客户端传来的目录部分),再去掉控制字符和 Windows 非法字符;
     * 这个名字<b>只用于展示和下载</b>,磁盘名另外生成。
     */
    private static String displayName(String rawName, String reportNo) {
        String name = rawName == null ? "" : rawName.trim().replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").trim();
        if (!StringUtils.hasText(name)) {
            name = (StringUtils.hasText(reportNo) ? reportNo : "report") + PDF_SUFFIX;
        }
        if (name.length() > MAX_NAME_LENGTH) {
            name = name.substring(0, MAX_NAME_LENGTH - PDF_SUFFIX.length()) + PDF_SUFFIX;
        }
        return name;
    }

    /** 扩展名 + content-type 必须同时是 PDF */
    private static void checkContentType(String fileName, String contentType) {
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(PDF_SUFFIX)) {
            throw new BizException("只支持 PDF 格式的报告文件(当前文件: " + fileName + ")");
        }
        String ct = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        if (!ct.startsWith(PDF_CONTENT_TYPE)) {
            throw new BizException("只支持 PDF 格式的报告文件(当前类型: "
                    + (ct.isEmpty() ? "未知" : contentType) + ")");
        }
    }

    private void checkSize(long size) {
        if (size <= 0) {
            throw new BizException("请选择要上传的 PDF 报告文件");
        }
        if (size > storage.maxBytes()) {
            throw new BizException("报告文件不能超过 " + storage.sizeLimitMb() + "MB(当前 "
                    + String.format(Locale.ROOT, "%.1f", size / 1024.0 / 1024.0) + "MB)");
        }
    }

    /** 读前 5 个字节认 %PDF-:content-type 是客户端说的,文件头才是文件自己说的 */
    private static void checkPdfMagic(MultipartFile file) {
        byte[] head = new byte[PDF_MAGIC.length];
        int read;
        try (InputStream in = file.getInputStream()) {
            read = in.readNBytes(head, 0, head.length);
        } catch (IOException e) {
            throw new BizException("读取上传文件失败,请重试");
        }
        if (read < PDF_MAGIC.length) {
            throw new BizException("文件内容不是有效的 PDF");
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (head[i] != PDF_MAGIC[i]) {
                throw new BizException("文件内容不是有效的 PDF(是不是只改了扩展名?)");
            }
        }
    }

    /* ==================== 路径 ==================== */

    /** 磁盘名:{reportNo}_{时间戳}.pdf —— 报告号是后端生成的,天然不含路径字符 */
    private static String diskName(ReportEntity report) {
        String no = StringUtils.hasText(report.getReportNo()) ? report.getReportNo() : "report";
        String safeNo = no.replaceAll("[^A-Za-z0-9_-]", "_");
        if (safeNo.isEmpty()) {
            safeNo = "report";
        }
        if (safeNo.length() > 40) {
            safeNo = safeNo.substring(0, 40);
        }
        return safeNo + "_" + LocalDateTime.now().format(STAMP) + PDF_SUFFIX;
    }

    /**
     * 把 file_path 拼到上传目录下,并确认结果没有跑到目录外面。
     * dir 必须是绝对且 normalize 过的;resolve 后再 normalize,绝对路径 / ../ 都会在这里被拒。
     */
    private static Path resolveIn(Path dir, String relativePath) {
        String name = relativePath == null ? "" : relativePath.trim();
        if (name.isEmpty() || name.indexOf('\0') >= 0) {
            throw new BizException("报告文件路径非法");
        }
        Path path = dir.resolve(name).normalize();
        if (!path.startsWith(dir)) {
            throw new BizException("报告文件路径非法");
        }
        return path;
    }
}
