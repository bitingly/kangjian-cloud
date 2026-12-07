package com.kangjian.cloud.report.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 检查项异常判定 —— 报告链路上唯一有医学含义的逻辑,边界必须钉死。
 *
 * <p>这里每个用例都对应一种真实录入的写法:带单位的值、血压的收缩压/舒张压、
 * 定性项的阴阳性、以及"参考范围根本解析不出来"的项。判错的代价是报告上
 * 把正常写成偏高(吓人)或把偏高写成正常(漏诊)。
 */
class ReportItemAnalyzerTest {

    private static final int NUMERIC = 1;
    private static final int QUALITATIVE = 2;
    private static final int TEXT = 3;
    private static final int IMAGE = 4;

    @Test
    @DisplayName("数值在区间内判正常")
    void normalInRange() {
        assertThat(ReportItemAnalyzer.judge("5.6", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
    }

    @Test
    @DisplayName("等于上下边界算正常(参考范围是闭区间)")
    void boundaryIsNormal() {
        assertThat(ReportItemAnalyzer.judge("4.0", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(ReportItemAnalyzer.judge("10.0", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
    }

    @Test
    @DisplayName("超出上限判偏高,低于下限判偏低")
    void outOfRange() {
        assertThat(ReportItemAnalyzer.judge("11.2", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.HIGH);
        assertThat(ReportItemAnalyzer.judge("3.1", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.LOW);
    }

    @Test
    @DisplayName("结果带箭头/空格也能抠出数字来比较")
    void toleratesNoisyValue() {
        assertThat(ReportItemAnalyzer.judge(" 11.2 ↑", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.HIGH);
    }

    @Test
    @DisplayName("血压:收缩压或舒张压任一越界都算异常")
    void bloodPressure() {
        String range = "90-140/60-90";

        assertThat(ReportItemAnalyzer.judge("118/76", range, NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        // 收缩压高
        assertThat(ReportItemAnalyzer.judge("150/80", range, NUMERIC))
                .isEqualTo(ReportItemAnalyzer.HIGH);
        // 舒张压高
        assertThat(ReportItemAnalyzer.judge("120/95", range, NUMERIC))
                .isEqualTo(ReportItemAnalyzer.HIGH);
        // 两者都低
        assertThat(ReportItemAnalyzer.judge("85/55", range, NUMERIC))
                .isEqualTo(ReportItemAnalyzer.LOW);
    }

    @Test
    @DisplayName("定性项:结果阳性判异常,阴性判正常")
    void qualitative() {
        assertThat(ReportItemAnalyzer.judge("阳性", "阴性", QUALITATIVE))
                .isEqualTo(ReportItemAnalyzer.POSITIVE);
        assertThat(ReportItemAnalyzer.judge("阴性", "阴性", QUALITATIVE))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(ReportItemAnalyzer.judge("+", "阴性", QUALITATIVE))
                .isEqualTo(ReportItemAnalyzer.POSITIVE);
    }

    @Test
    @DisplayName("文本与图片类不判异常(没有偏高偏低的概念)")
    void textAndImageNeverAbnormal() {
        assertThat(ReportItemAnalyzer.judge("11.2", "4.0-10.0", TEXT))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(ReportItemAnalyzer.judge("11.2", "4.0-10.0", IMAGE))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
    }

    @Test
    @DisplayName("结果为空视为未检,不算异常")
    void blankResult() {
        assertThat(ReportItemAnalyzer.judge("", "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(ReportItemAnalyzer.judge(null, "4.0-10.0", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
    }

    @Test
    @DisplayName("参考范围解析不出来时不猜,判正常")
    void unparsableRangeIsNormal() {
        // "—" 是定性项常见写法,数值项遇到它不该凭空造一个"偏低"
        assertThat(ReportItemAnalyzer.judge("11.2", "—", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(ReportItemAnalyzer.judge("11.2", "见报告", NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(ReportItemAnalyzer.judge("11.2", null, NUMERIC))
                .isEqualTo(ReportItemAnalyzer.NORMAL);
    }

    @Test
    @DisplayName("历史数据没有 result_type 时,按参考范围推断为定性项")
    void infersTypeWhenMissing() {
        // 改造前生成的 app_report_item 没有 result_type 列
        assertThat(ReportItemAnalyzer.judge("阳性", "阴性", null))
                .isEqualTo(ReportItemAnalyzer.POSITIVE);
        assertThat(ReportItemAnalyzer.judge("11.2", "4.0-10.0", null))
                .isEqualTo(ReportItemAnalyzer.HIGH);
    }

    @Test
    @DisplayName("异常标记转中文:正常返回空串而不是 null")
    void flagText() {
        assertThat(ReportItemAnalyzer.flagText(ReportItemAnalyzer.HIGH)).isEqualTo("偏高");
        assertThat(ReportItemAnalyzer.flagText(ReportItemAnalyzer.LOW)).isEqualTo("偏低");
        assertThat(ReportItemAnalyzer.flagText(ReportItemAnalyzer.POSITIVE)).isEqualTo("阳性");
        assertThat(ReportItemAnalyzer.flagText(ReportItemAnalyzer.NORMAL)).isEmpty();
        assertThat(ReportItemAnalyzer.flagText(null)).isEmpty();
    }
}
