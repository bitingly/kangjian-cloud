package com.kangjian.cloud.report.support;

import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 结构化体检报告导出(POI / XSSF)。
 *
 * <p><b>导出什么:</b> 门店与报告头信息、按检查组排列的检查项明细(结果 / 单位 / 参考范围 /
 * 提示)、异常项汇总、总检结论与健康建议、主检医生。导出的是一份可以打印签字的完整报告,
 * 不是"把数据导成表格"。
 *
 * <p><b>为什么用 xlsx 而不是 docx:</b> xlsx 的列宽、合并、条件着色是结构化表格的天然强项,
 * 而"体检报告"的主体就是一张分组表格;docx 要用表格 + 分页控制拼版,同样的效果代码量翻倍。
 * 需要 PDF 时由使用者另存,不在服务端生成(POI 转 PDF 会引入字体依赖,中文环境容易乱码)。
 *
 * <p><b>样式全部复用:</b> 每个单元格都 new 一个 CellStyle 会在 30 多行时触发
 * POI 的 64000 样式上限警告。这里在方法开头建好 7 个样式,逐行复用。
 *
 * <p><b>异常项不靠前端传:</b> 提示列直接读 {@code abnormal_flag}(由 ReportItemAnalyzer 在录入时算好),
 * 所以导出结果和录入页看到的永远一致。
 */
@Component
public class ReportExcelExporter {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 六列:检查组 / 检查项 / 结果 / 单位 / 参考范围 / 提示 */
    private static final int COL_GROUP = 0;
    private static final int COL_ITEM = 1;
    private static final int COL_RESULT = 2;
    private static final int COL_UNIT = 3;
    private static final int COL_RANGE = 4;
    private static final int COL_FLAG = 5;
    private static final int COL_COUNT = 6;

    /**
     * 生成 xlsx 字节。
     *
     * @param report      报告(结论 / 建议 / 医生在这上面)
     * @param appointment 预约(体检人 / 体检日期)
     * @param packageName 套餐名
     * @param storeName   门店名
     * @param items       已录入的检查项(按 sort 排好)
     */
    public byte[] toXlsx(ReportEntity report, AppointmentEntity appointment,
                         String packageName, String storeName,
                         List<ReportItemEntity> items) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = wb.createSheet("体检报告");
            Styles styles = new Styles(wb);
            setupColumns(sheet);

            int rowIndex = 0;

            // ① 标题
            Row titleRow = sheet.createRow(rowIndex++);
            titleRow.setHeightInPoints(32);
            write(titleRow, COL_GROUP, (StringUtils.hasText(storeName) ? storeName : "康检云") + "  健康体检报告", styles.title);
            sheet.addMergedRegion(new CellRangeAddress(0, 0, COL_GROUP, COL_FLAG - 1));

            // ② 报告头信息(两行 × 三格)
            rowIndex = writeMeta(sheet, rowIndex, styles, report, appointment, packageName, items);

            // ③ 明细表头
            Row head = sheet.createRow(rowIndex++);
            head.setHeightInPoints(20);
            String[] headers = {"检查组", "检查项目", "结果", "单位", "参考范围", "提示"};
            for (int i = 0; i < headers.length; i++) {
                write(head, i, headers[i], styles.head);
            }

            // ④ 明细,同组跨行合并
            int groupStart = rowIndex;
            String currentGroup = null;
            for (ReportItemEntity item : items) {
                String group = StringUtils.hasText(item.getGroupName()) ? item.getGroupName() : "其他";
                boolean newGroup = !group.equals(currentGroup);
                if (newGroup && currentGroup != null) {
                    mergeGroup(sheet, groupStart, rowIndex - 1);
                    groupStart = rowIndex;
                }

                Row row = sheet.createRow(rowIndex++);
                row.setHeightInPoints(18);
                // 组名只写在组首行,其余行留空(合并后看起来是一格)
                write(row, COL_GROUP, newGroup ? group : "", styles.center);
                write(row, COL_ITEM, nz(item.getItemName()), styles.left);
                write(row, COL_RESULT, nz(item.getResultValue()), styles.left);
                write(row, COL_UNIT, nz(item.getUnit()), styles.center);
                write(row, COL_RANGE, nz(item.getRefRange()), styles.center);

                boolean abnormal = item.getAbnormalFlag() != null
                        && item.getAbnormalFlag() != ReportItemAnalyzer.NORMAL;
                write(row, COL_FLAG, ReportItemAnalyzer.flagText(item.getAbnormalFlag()),
                        abnormal ? styles.abnormal : styles.center);

                currentGroup = group;
            }
            if (currentGroup != null) {
                mergeGroup(sheet, groupStart, rowIndex - 1);
            }
            if (items.isEmpty()) {
                Row empty = sheet.createRow(rowIndex++);
                write(empty, COL_GROUP, "本报告暂无录入结果", styles.left);
                sheet.addMergedRegion(new CellRangeAddress(rowIndex - 1, rowIndex - 1, COL_GROUP, COL_FLAG - 1));
            }

            // 冻结表头:滚动时表头行固定可见。冻结行数 = 表头行索引 + 1
            sheet.createFreezePane(0, head.getRowNum() + 1);

            // ⑤ 结论区
            rowIndex = writeConclusion(sheet, rowIndex, styles, report, items);

            wb.write(out);
            return out.toByteArray();
        }
    }

    /** 文件名建议:报告号 + 体检人,下载时前端/浏览器据此命名 */
    public String recommendedFileName(ReportEntity report, AppointmentEntity appointment) {
        String no = StringUtils.hasText(report.getReportNo()) ? report.getReportNo() : "report";
        String who = appointment != null && StringUtils.hasText(appointment.getMemberName())
                ? "-" + appointment.getMemberName() : "";
        return no + who + "-体检报告.xlsx";
    }

    /* ==================== 分区 ==================== */

    private int writeMeta(Sheet sheet, int rowIndex, Styles styles, ReportEntity report,
                          AppointmentEntity appt, String packageName, List<ReportItemEntity> items) {
        int abnormal = countAbnormal(items);
        int filled = (int) items.stream()
                .filter(i -> StringUtils.hasText(i.getResultValue()))
                .count();

        // 第一行:报告编号 / 姓名 / 体检日期
        Row r1 = sheet.createRow(rowIndex++);
        write(r1, 0, "报告编号：" + nz(report.getReportNo()), styles.meta);
        write(r1, 2, "姓　　名：" + memberName(appt), styles.meta);
        write(r1, 4, "体检日期：" + examDate(appt), styles.meta);
        sheet.addMergedRegion(new CellRangeAddress(r1.getRowNum(), r1.getRowNum(), 0, 1));
        sheet.addMergedRegion(new CellRangeAddress(r1.getRowNum(), r1.getRowNum(), 2, 3));
        sheet.addMergedRegion(new CellRangeAddress(r1.getRowNum(), r1.getRowNum(), 4, 5));

        // 第二行:套餐 / 已检项数 / 异常项数
        Row r2 = sheet.createRow(rowIndex++);
        write(r2, 0, "体检套餐：" + nz(packageName), styles.meta);
        write(r2, 2, "检查项：" + filled + " / " + items.size(), styles.meta);
        write(r2, 4, "异常项：" + abnormal, abnormal > 0 ? styles.metaWarn : styles.meta);
        sheet.addMergedRegion(new CellRangeAddress(r2.getRowNum(), r2.getRowNum(), 0, 1));
        sheet.addMergedRegion(new CellRangeAddress(r2.getRowNum(), r2.getRowNum(), 2, 3));
        sheet.addMergedRegion(new CellRangeAddress(r2.getRowNum(), r2.getRowNum(), 4, 5));

        return rowIndex;
    }

    private int writeConclusion(Sheet sheet, int rowIndex, Styles styles,
                                ReportEntity report, List<ReportItemEntity> items) {
        rowIndex++;   // 空一行

        rowIndex = writeBlock(sheet, rowIndex, styles, "总检结论",
                StringUtils.hasText(report.getConclusion())
                        ? report.getConclusion() : defaultConclusion(items));

        rowIndex = writeBlock(sheet, rowIndex, styles, "健康建议",
                StringUtils.hasText(report.getAdvice()) ? report.getAdvice() : "—");

        Row sign = sheet.createRow(rowIndex++);
        sign.setHeightInPoints(24);
        write(sign, 0, "主检医生：" + (StringUtils.hasText(report.getExamDoctor()) ? report.getExamDoctor() : "—"), styles.meta);
        String when = report.getGeneratedTime() == null
                ? "" : "　　报告日期：" + report.getGeneratedTime().format(DATETIME_FMT);
        write(sign, 3, when, styles.meta);
        sheet.addMergedRegion(new CellRangeAddress(sign.getRowNum(), sign.getRowNum(), 0, 2));
        sheet.addMergedRegion(new CellRangeAddress(sign.getRowNum(), sign.getRowNum(), 3, 5));

        return rowIndex;
    }

    /** 标签一格 + 内容跨列,内容自动换行 */
    private int writeBlock(Sheet sheet, int rowIndex, Styles styles, String label, String content) {
        Row row = sheet.createRow(rowIndex++);
        row.setHeightInPoints(46);
        write(row, 0, label, styles.label);
        write(row, 1, content, styles.wrap);
        sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), 1, COL_FLAG - 1));
        return rowIndex;
    }

    /** 没有写结论时给一句基于异常数的客观结论,不留白 */
    private static String defaultConclusion(List<ReportItemEntity> items) {
        int abnormal = countAbnormal(items);
        if (abnormal == 0) {
            return "本次体检各项结果均在参考范围内,未见明显异常。";
        }
        return "本次体检共发现 " + abnormal + " 项结果偏离参考范围,详见上表提示列,建议到相应专科复查。";
    }

    private static int countAbnormal(List<ReportItemEntity> items) {
        return (int) items.stream()
                .filter(i -> i.getAbnormalFlag() != null && i.getAbnormalFlag() != ReportItemAnalyzer.NORMAL)
                .count();
    }

    /* ==================== 工具 ==================== */

    private static void setupColumns(Sheet sheet) {
        sheet.setColumnWidth(COL_GROUP, 16 * 256);
        sheet.setColumnWidth(COL_ITEM, 24 * 256);
        sheet.setColumnWidth(COL_RESULT, 18 * 256);
        sheet.setColumnWidth(COL_UNIT, 12 * 256);
        sheet.setColumnWidth(COL_RANGE, 16 * 256);
        sheet.setColumnWidth(COL_FLAG, 10 * 256);
    }

    /** 同组跨行合并:只合并"检查组"这一列 */
    private static void mergeGroup(Sheet sheet, int start, int end) {
        if (end <= start) {
            return;
        }
        sheet.addMergedRegion(new CellRangeAddress(start, end, COL_GROUP, COL_GROUP));
    }

    private static void write(Row row, int col, String value, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(value == null ? "" : value);
        cell.setCellStyle(style);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String memberName(AppointmentEntity appt) {
        return appt == null || !StringUtils.hasText(appt.getMemberName()) ? "—" : appt.getMemberName();
    }

    private static String examDate(AppointmentEntity appt) {
        if (appt == null || appt.getExamDate() == null) {
            return "—";
        }
        return appt.getExamDate().format(DATE_FMT);
    }

    /** 一次导出用到的 7 个样式,建一次、复用到底 */
    private static final class Styles {

        final CellStyle title;
        final CellStyle meta;
        final CellStyle metaWarn;
        final CellStyle head;
        final CellStyle left;
        final CellStyle center;
        final CellStyle abnormal;
        final CellStyle label;
        final CellStyle wrap;

        Styles(XSSFWorkbook wb) {
            Font big = wb.createFont();
            big.setBold(true);
            big.setFontHeightInPoints((short) 16);

            Font bold = wb.createFont();
            bold.setBold(true);
            bold.setFontHeightInPoints((short) 10);

            Font normal = wb.createFont();
            normal.setFontHeightInPoints((short) 10);

            Font red = wb.createFont();
            red.setFontHeightInPoints((short) 10);
            red.setBold(true);
            red.setColor(IndexedColors.RED.getIndex());

            title = wb.createCellStyle();
            title.setFont(big);
            title.setAlignment(HorizontalAlignment.CENTER);
            title.setVerticalAlignment(VerticalAlignment.CENTER);

            meta = wb.createCellStyle();
            meta.setFont(normal);
            meta.setVerticalAlignment(VerticalAlignment.CENTER);

            metaWarn = wb.createCellStyle();
            metaWarn.setFont(red);
            metaWarn.setVerticalAlignment(VerticalAlignment.CENTER);

            head = wb.createCellStyle();
            head.setFont(bold);
            head.setAlignment(HorizontalAlignment.CENTER);
            head.setVerticalAlignment(VerticalAlignment.CENTER);
            head.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            border(head);

            left = wb.createCellStyle();
            left.setFont(normal);
            left.setVerticalAlignment(VerticalAlignment.CENTER);
            border(left);

            center = wb.createCellStyle();
            center.setFont(normal);
            center.setAlignment(HorizontalAlignment.CENTER);
            center.setVerticalAlignment(VerticalAlignment.CENTER);
            border(center);

            abnormal = wb.createCellStyle();
            abnormal.setFont(red);
            abnormal.setAlignment(HorizontalAlignment.CENTER);
            abnormal.setVerticalAlignment(VerticalAlignment.CENTER);
            border(abnormal);

            label = wb.createCellStyle();
            label.setFont(bold);
            label.setVerticalAlignment(VerticalAlignment.CENTER);
            border(label);

            wrap = wb.createCellStyle();
            wrap.setFont(normal);
            wrap.setWrapText(true);
            wrap.setVerticalAlignment(VerticalAlignment.CENTER);
            border(wrap);
        }

        private static void border(CellStyle style) {
            style.setBorderTop(BorderStyle.THIN);
            style.setBorderBottom(BorderStyle.THIN);
            style.setBorderLeft(BorderStyle.THIN);
            style.setBorderRight(BorderStyle.THIN);
        }
    }
}
