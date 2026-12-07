package com.kangjian.cloud.report.support;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 检查项异常判定 —— 这是结构化报告里唯一"有医学含义"的一段逻辑。
 *
 * <p><b>为什么不用随机数生成结果:</b> 本项目早期版本用 {@code ReportValueFactory}
 * 按参考范围随机造了一批落在合理区间的假数据,好让报告页看起来有内容。
 * 那段代码已经停用并明确标注"不要接回报告链路"—— 假医疗数据写进用户档案,
 * 演示看着热闹,真按它去解读就是错的。现在结果由医生逐项录入,
 * 由本类判断"这个结果相对参考范围是高还是低",规则可查、可测、能解释。
 *
 * <p><b>判定按结果类型分四种:</b>
 * <table border="1">
 *   <tr><th>result_type</th><th>怎么判</th></tr>
 *   <tr><td>1 数值</td><td>与参考范围比:低于下限=偏低,高于上限=偏高(闭区间,等于边界算正常)</td></tr>
 *   <tr><td>2 阴阳性</td><td>结果含"阳性"/"+"=阳性;含"阴性"/"未见"=正常</td></tr>
 *   <tr><td>3 文本</td><td>不判(如"未见异常"、医生描述),异常标记恒为 0</td></tr>
 *   <tr><td>4 图片</td><td>不判(影像类,由医生另行出具结论)</td></tr>
 * </table>
 *
 * <p><b>参考范围解析不出来时一律判正常</b>,而不是猜。宁可漏报一个异常,
 * 也不能把"参考值 阴性"这种定性项当成数值去比较,凭空造出一个"偏高"。
 */
public final class ReportItemAnalyzer {

    public static final int NORMAL = 0;
    public static final int HIGH = 1;
    public static final int LOW = 2;
    public static final int POSITIVE = 3;

    /** 普通区间:7-40 / 3.5-5.5 */
    private static final Pattern RANGE = Pattern.compile(
            "^\\s*(-?\\d+(?:\\.\\d+)?)\\s*[-~—至]\\s*(-?\\d+(?:\\.\\d+)?)\\s*$");

    /** 血压式:90-140/60-90 */
    private static final Pattern BP_RANGE = Pattern.compile(
            "^\\s*(-?\\d+(?:\\.\\d+)?)\\s*[-~]\\s*(-?\\d+(?:\\.\\d+)?)\\s*/\\s*(-?\\d+(?:\\.\\d+)?)\\s*[-~]\\s*(-?\\d+(?:\\.\\d+)?)\\s*$");

    /** 从结果里抠出数字(容忍 "11.2"、"11.2↑"、" 11.2 " 这类写法) */
    private static final Pattern NUMBER = Pattern.compile("(-?\\d+(?:\\.\\d+)?)");

    private ReportItemAnalyzer() {
    }

    /**
     * 判定一项结果。
     *
     * @param resultValue 医生录入的结果值,可为空(未填)
     * @param refRange    参考范围快照
     * @param resultType  1数值 2阴阳性 3文本 4图片,null 时按参考范围猜
     * @return 0正常 1偏高 2偏低 3阳性
     */
    public static int judge(String resultValue, String refRange, Integer resultType) {
        if (resultValue == null || resultValue.isBlank()) {
            return NORMAL;
        }
        int type = resolveType(refRange, resultType);

        if (type == 2) {
            return judgeQualitative(resultValue);
        }
        if (type == 3 || type == 4) {
            // 文本/图片类没有"偏高偏低"的概念
            return NORMAL;
        }
        return judgeNumeric(resultValue, refRange);
    }

    /**
     * 结果类型缺失时的推断:参考范围里出现"阴性/未见/正常"就当定性项。
     * <p>历史数据(改造前生成的 app_report_item)没有 result_type 列,靠这条兜底。
     */
    private static int resolveType(String refRange, Integer resultType) {
        if (resultType != null && resultType >= 1 && resultType <= 4) {
            return resultType;
        }
        String range = refRange == null ? "" : refRange;
        if (range.contains("阴性") || range.contains("未见") || range.contains("正常")) {
            return 2;
        }
        return 1;
    }

    /** 定性项:阳性一律算异常;其余(阴性 / 未见异常)算正常 */
    private static int judgeQualitative(String value) {
        String v = value.trim();
        if (v.contains("阳性") || v.equals("+") || v.equals("++") || v.equals("+++")) {
            return POSITIVE;
        }
        return NORMAL;
    }

    private static int judgeNumeric(String value, String refRange) {
        String range = refRange == null ? "" : refRange.trim();
        if (range.isEmpty()) {
            return NORMAL;
        }

        // ① 血压式:收缩压与舒张压各有区间,任一越界都算异常
        Matcher bp = BP_RANGE.matcher(range);
        if (bp.matches()) {
            return judgeBloodPressure(value,
                    toDouble(bp.group(1)), toDouble(bp.group(2)),
                    toDouble(bp.group(3)), toDouble(bp.group(4)));
        }

        // ② 普通区间
        Matcher m = RANGE.matcher(range);
        if (!m.matches()) {
            // 参考范围是"阴性"/"未见异常"以外的自由文本 → 不判,不猜
            return NORMAL;
        }
        double low = toDouble(m.group(1));
        double high = toDouble(m.group(2));
        Double v = firstNumber(value);
        if (v == null) {
            return NORMAL;
        }
        if (v > high) {
            return HIGH;
        }
        if (v < low) {
            return LOW;
        }
        return NORMAL;
    }

    /** 收缩压异常优先报(临床上更受关注),两者都正常才算正常 */
    private static int judgeBloodPressure(String value, double sysLow, double sysHigh,
                                          double diaLow, double diaHigh) {
        String[] parts = value.split("/");
        if (parts.length < 2) {
            Double single = firstNumber(value);
            if (single == null) {
                return NORMAL;
            }
            return compare(single, sysLow, sysHigh);
        }
        Double sys = firstNumber(parts[0]);
        Double dia = firstNumber(parts[1]);
        if (sys == null || dia == null) {
            return NORMAL;
        }
        int sysFlag = compare(sys, sysLow, sysHigh);
        if (sysFlag != NORMAL) {
            return sysFlag;
        }
        return compare(dia, diaLow, diaHigh);
    }

    private static int compare(double value, double low, double high) {
        if (value > high) {
            return HIGH;
        }
        if (value < low) {
            return LOW;
        }
        return NORMAL;
    }

    private static Double firstNumber(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = NUMBER.matcher(text);
        if (!m.find()) {
            return null;
        }
        try {
            return Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double toDouble(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0d;
        }
    }

    /** 异常标记 → 中文,导出报告与前端展示共用一套话术 */
    public static String flagText(Integer flag) {
        if (flag == null) {
            return "";
        }
        return switch (flag) {
            case HIGH -> "偏高";
            case LOW -> "偏低";
            case POSITIVE -> "阳性";
            default -> "";
        };
    }
}
