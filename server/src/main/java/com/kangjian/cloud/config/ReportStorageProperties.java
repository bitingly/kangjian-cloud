package com.kangjian.cloud.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 体检报告文件存储配置(kj.report.*)。
 *
 * 报告内容由体检机构出具,管理端只负责把 PDF 传上来 —— 所以这里只有两件事:
 * 存哪个目录、单个文件最大多少。
 *
 * yml 里写 upload-dir / max-size-mb,字段叫 uploadDir / maxSizeMb ——
 *   Spring 的 relaxed binding 自动把 kebab-case 映射成 camelCase(参考 PayProperties)。
 */
@Data
@Component
@ConfigurationProperties(prefix = "kj.report")
public class ReportStorageProperties {

    /**
     * 上传目录。<b>相对路径按服务启动目录解析</b>(默认从 server/ 启动 → server/uploads/reports)。
     * 生产建议配绝对路径或挂载盘;整个 uploads/ 已被 .gitignore 忽略,不要提交上传的文件。
     */
    private String uploadDir = "./uploads/reports";

    /** 单个报告文件大小上限(MB),默认 20 */
    private Integer maxSizeMb = 20;

    /** 实际生效的大小上限(MB):没配 / 配错时按 20 */
    public int sizeLimitMb() {
        return maxSizeMb == null || maxSizeMb <= 0 ? 20 : maxSizeMb;
    }

    /** 实际生效的大小上限(字节) */
    public long maxBytes() {
        return (long) sizeLimitMb() * 1024L * 1024L;
    }
}
