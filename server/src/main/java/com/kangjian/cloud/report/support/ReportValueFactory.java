package com.kangjian.cloud.report.support;

import com.kangjian.cloud.product.pkg.vo.PackageItemVo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 体检结果值生成器(演示用)。
 * <p>
 * <b>已停用:报告结果以管理端上传的 PDF 原件为准。</b>
 * 本类不再被任何业务代码调用(仅保留代码与单测,防止历史分支/文档引用时编译不过),
 * 也<b>不要</b>再接回报告生成链路 —— 它产出的是随机假医疗数据。
 * <p>
 * 真实业务里这些值由检验设备/LIS 系统回传,本项目没有那些数据源,
 * 早先在"完成体检"时按套餐的检查项和参考范围生成一批落在合理区间的值,
 * 让报告页有真实感的数据可看。现在报告页只展示 PDF 原件,这部分不再使用。
 * <p>
 * 规则优先级:
 * 1. 按项目名命中常见项(身高/体重/血压/心率/体温/视力)→ 用固定合理区间;
 * 2. 参考范围能解析成 "a-b" 或 "收缩压/舒张压" → 在区间内取值;
 * 3. 定性项(阴性/未见异常/—) → 直接给文字结论。
 * <p>
 * 异常项:每份报告最多 2 项,按概率挑;数值项越界约 10%~30%,定性项给"阳性"。
 */
public final class ReportValueFactory {

    /** 每份报告最多制造几项异常:太多显得像重病,太少显不出"异常提醒"功能 */
    private static final int MAX_ABNORMAL = 2;
    /** 单项被判为异常的概率 */
    private static final double ABNORMAL_RATE = 0.28;
    /**
     * 这些项目临床上"偏低"没有意义(转氨酶低不是病),异常只往高走。
     * 不加这个限制,演示时会出现"谷丙转氨酶 3 U/L 偏低"这种内行一眼看出不对的数据。
     */
    private static final List<String> HIGH_ONLY = List.of(
            "转氨酶", "血糖", "葡萄糖", "胆固醇", "甘油三酯", "尿酸", "肌酐", "胆红素");

    /** 普通数值区间:7-40 / 3.5-5.5 */
    private static final Pattern RANGE = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*[-~]\\s*(-?\\d+(?:\\.\\d+)?)");
    /** 血压式:90-140/60-90 */
    private static final Pattern BP_RANGE = Pattern.compile(
            "(-?\\d+(?:\\.\\d+)?)\\s*[-~]\\s*(-?\\d+(?:\\.\\d+)?)\\s*/\\s*(-?\\d+(?:\\.\\d+)?)\\s*[-~]\\s*(-?\\d+(?:\\.\\d+)?)");

    private ReportValueFactory() {
    }

    /** 一项的采样结果 */
    public record Sample(String value, int abnormalFlag, String advice) {
        public boolean abnormal() {
            return abnormalFlag != 0;
        }
    }

    /**
     * 为一份报告生成全部检查项的采样结果,顺序与传入 items 一致。
     *
     * @param random 外部传入,单测里传固定种子的 Random 就能复现
     */
    public static List<Sample> samples(List<PackageItemVo> items, Random random) {
        List<Sample> out = new ArrayList<>(items.size());
        int abnormalUsed = 0;
        for (PackageItemVo item : items) {
            boolean wantAbnormal = abnormalUsed < MAX_ABNORMAL && random.nextDouble() < ABNORMAL_RATE;
            Sample s = sample(item.getItemName(), item.getRefRange(), wantAbnormal, random);
            if (s.abnormal()) {
                abnormalUsed++;
            }
            out.add(s);
        }
        return out;
    }

    public static Sample sample(String itemName, String refRange, boolean abnormal, Random random) {
        String name = itemName == null ? "" : itemName;

        // 身高没有"异常"的概念,直接给个合理值,不参与异常标记
        if (name.contains("身高")) {
            return new Sample(String.valueOf(158 + random.nextInt(26)), 0, null);   // 158~183
        }

        // 1. 常见项按名字走固定区间
        String special = specialValue(name, abnormal, random);
        if (special != null) {
            return new Sample(special, abnormal ? 1 : 0, abnormal ? advice(name) : null);
        }

        String range = refRange == null ? "" : refRange.trim();

        // 2. 定性项
        if (isQualitative(range)) {
            if (abnormal) {
                return new Sample("阳性", 3, "结果阳性,建议到专科进一步检查");
            }
            return new Sample(qualitativeNormal(range), 0, null);
        }

        // 3. 血压式区间
        Matcher bp = BP_RANGE.matcher(range);
        if (bp.find()) {
            double sLow = Double.parseDouble(bp.group(1));
            double sHigh = Double.parseDouble(bp.group(2));
            double dLow = Double.parseDouble(bp.group(3));
            double dHigh = Double.parseDouble(bp.group(4));
            if (abnormal) {
                int s = (int) Math.round(sHigh + span(sLow, sHigh) * 0.25);
                int d = (int) Math.round(dHigh + span(dLow, dHigh) * 0.2);
                return new Sample(s + "/" + d, 1, advice(name));
            }
            int s = (int) Math.round(pick(sLow, sHigh, random));
            int d = (int) Math.round(pick(dLow, dHigh, random));
            return new Sample(s + "/" + d, 0, null);
        }

        // 4. 普通数值区间
        Matcher m = RANGE.matcher(range);
        if (m.find()) {
            double low = Double.parseDouble(m.group(1));
            double high = Double.parseDouble(m.group(2));
            boolean decimal = m.group(1).contains(".") || m.group(2).contains(".");
            if (abnormal) {
                // 偏高为主(临床上偏高更常见);只有"偏低有意义"的项目才允许往下走
                boolean highSide = HIGH_ONLY.stream().anyMatch(name::contains) || random.nextBoolean();
                double v = highSide
                        ? high + span(low, high) * (0.1 + random.nextDouble() * 0.2)
                        : low - span(low, high) * (0.1 + random.nextDouble() * 0.2);
                return new Sample(format(v, decimal), highSide ? 1 : 2, advice(name));
            }
            return new Sample(format(pick(low, high, random), decimal), 0, null);
        }

        // 5. 什么都没有:给一句中性结论,别留空
        return new Sample(abnormal ? "异常" : "未见异常", abnormal ? 3 : 0, abnormal ? advice(name) : null);
    }

    /* ==================== 常见项 ==================== */

    private static String specialValue(String name, boolean abnormal, Random random) {
        if (name.contains("体重")) {
            double w = 52 + random.nextDouble() * 34;   // 52.0~86.0
            return format(w, true);
        }
        if (name.contains("血压")) {
            if (abnormal) {
                return (142 + random.nextInt(10)) + "/" + (92 + random.nextInt(6));
            }
            return (108 + random.nextInt(28)) + "/" + (68 + random.nextInt(18));
        }
        if (name.contains("心率") || name.contains("脉搏")) {
            return String.valueOf(abnormal ? 102 + random.nextInt(10) : 62 + random.nextInt(30));
        }
        if (name.contains("体温")) {
            return abnormal ? "37.6" : format(36.2 + random.nextDouble() * 0.7, true);
        }
        if (name.contains("视力")) {
            return abnormal ? "4.4" : format(4.6 + random.nextDouble() * 0.6, true);
        }
        return null;
    }

    /* ==================== 工具 ==================== */

    private static boolean isQualitative(String range) {
        String r = range.toLowerCase(Locale.ROOT);
        return r.isEmpty() || r.equals("—") || r.equals("-")
                || r.contains("阴性") || r.contains("未见") || r.contains("正常");
    }

    private static String qualitativeNormal(String range) {
        if (range.contains("未见")) {
            return "未见异常";
        }
        if (range.contains("阴性")) {
            return "阴性";
        }
        return "正常";
    }

    /** 在区间内侧取随机值,避开两端 10%,看起来更像真实体检数据 */
    private static double pick(double low, double high, Random random) {
        double span = span(low, high);
        return low + span * (0.12 + random.nextDouble() * 0.76);
    }

    private static double span(double low, double high) {
        return Math.max(Math.abs(high - low), 1e-6);
    }

    private static String format(double v, boolean decimal) {
        BigDecimal bd = BigDecimal.valueOf(v).setScale(decimal ? 1 : 0, RoundingMode.HALF_UP);
        return bd.toPlainString();
    }

    private static String advice(String name) {
        if (name.contains("血压")) {
            return "血压偏高,建议低盐饮食、规律作息并复查";
        }
        if (name.contains("转氨酶") || name.contains("肝")) {
            return "轻度异常,建议避免饮酒和熬夜,1 个月后复查";
        }
        if (name.contains("血糖") || name.contains("葡萄糖")) {
            return "血糖偏高,建议控制精制碳水摄入并复查";
        }
        if (name.contains("血脂") || name.contains("胆固醇") || name.contains("甘油三酯")) {
            return "血脂偏高,建议减少油腻饮食并适度运动";
        }
        if (name.contains("体重") || name.contains("BMI")) {
            return "体重指数偏离参考范围,建议控制饮食并增加运动";
        }
        return "结果偏离参考范围,建议复查";
    }
}
