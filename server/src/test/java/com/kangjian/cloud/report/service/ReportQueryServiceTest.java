package com.kangjian.cloud.report.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 报告状态文字。
 *
 * <p>PDF 下线后报告只剩一个状态来源:体检记录(0 未开始 / 1 录入中 / 2 待审核 / 3 已审核)。
 * 这组用例卡住的是"别再把 app_report.status 那套待上传语义接回来":
 * 任何非 0-3 的值都按未开始显示,不编造"已完成"。
 */
class ReportQueryServiceTest {

    @Test
    @DisplayName("状态码 → 中文:四种推进状态全覆盖")
    void mapsExamStatus() {
        assertThat(ReportQueryService.statusText(0)).isEqualTo("未开始");
        assertThat(ReportQueryService.statusText(1)).isEqualTo("录入中");
        assertThat(ReportQueryService.statusText(2)).isEqualTo("待审核");
        assertThat(ReportQueryService.statusText(3)).isEqualTo("已审核");
    }

    @Test
    @DisplayName("体检记录缺失 / 状态为空:按未开始,不显示已审核")
    void treatsMissingExamAsNotStarted() {
        assertThat(ReportQueryService.statusText(null)).isEqualTo("未开始");
    }

    @Test
    @DisplayName("历史脏数据(旧 PDF 时代的 status):不映射成已审核")
    void unknownStatusFallsBackToNotStarted() {
        assertThat(ReportQueryService.statusText(9)).isEqualTo("未开始");
        assertThat(ReportQueryService.statusText(-1)).isEqualTo("未开始");
    }
}
