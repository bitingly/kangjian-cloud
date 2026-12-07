package com.kangjian.cloud.report.support;

import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 导出的 xlsx 必须"能被 Excel 打开且内容对得上" —— 所以这里不验 API 调用,
 * 直接把生成的字节读回来检查单元格。生成了一份空壳文件但测试全绿,是这类
 * 导出功能最容易出的假成功。
 */
class ReportExcelExporterTest {

    private final ReportExcelExporter exporter = new ReportExcelExporter();

    @Test
    @DisplayName("报告头、明细、结论都写进同一张表,且顺序正确")
    void writesHeaderItemsAndConclusion() throws Exception {
        byte[] bytes = exporter.toXlsx(report(), appointment(), "入职体检套餐", "康检云体检中心", items());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheet("体检报告");
            assertThat(sheet).isNotNull();

            // 标题:门店 + 健康体检报告
            assertThat(cell(sheet, 0, 0)).contains("康检云体检中心").contains("健康体检报告");

            String all = dump(sheet);
            assertThat(all).contains("报告编号：RPT20261207001");
            assertThat(all).contains("姓名：张三".replace("姓名", "姓　　名"));
            assertThat(all).contains("入职体检套餐");

            // 表头
            Row header = findRow(sheet, "检查项目");
            assertThat(header).isNotNull();
            assertThat(cell(sheet, header.getRowNum(), 1)).isEqualTo("检查项目");
            assertThat(cell(sheet, header.getRowNum(), 5)).isEqualTo("提示");

            // 明细:两项,一项正常一项偏高
            Row normal = findRow(sheet, "白细胞计数");
            Row high = findRow(sheet, "谷丙转氨酶");
            assertThat(normal).isNotNull();
            assertThat(high).isNotNull();
            assertThat(cell(sheet, normal.getRowNum(), 2)).isEqualTo("5.6");
            assertThat(cell(sheet, normal.getRowNum(), 5)).isEmpty();
            assertThat(cell(sheet, high.getRowNum(), 2)).isEqualTo("58");
            assertThat(cell(sheet, high.getRowNum(), 5)).isEqualTo("偏高");

            // 结论与建议
            assertThat(all).contains("总检结论").contains("1 项结果偏离参考范围");
            assertThat(all).contains("健康建议").contains("避免饮酒");
        }
    }

    @Test
    @DisplayName("同检查组跨行合并,不是每行重复写一遍组名")
    void mergesGroupCells() throws Exception {
        byte[] bytes = exporter.toXlsx(report(), appointment(), "套餐", "门店", items());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheet("体检报告");
            List<CellRangeAddress> merged = sheet.getMergedRegions();

            // 两个项目同属"血常规" → 第 0 列有一段跨两行的合并
            boolean groupMerged = merged.stream()
                    .anyMatch(r -> r.getFirstColumn() == 0 && r.getLastColumn() == 0
                            && r.getLastRow() > r.getFirstRow());
            assertThat(groupMerged).isTrue();
        }
    }

    @Test
    @DisplayName("没有写结论时按异常数自动给一句,不留空白")
    void derivesConclusionWhenMissing() throws Exception {
        ReportEntity r = report();
        r.setConclusion(null);

        byte[] bytes = exporter.toXlsx(r, appointment(), "套餐", "门店", items());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            String all = dump(wb.getSheet("体检报告"));
            assertThat(all).contains("本次体检共发现 1 项结果偏离参考范围");
        }
    }

    @Test
    @DisplayName("一条结果都没有时不崩,并明确说明暂无结果")
    void handlesEmptyItems() throws Exception {
        byte[] bytes = exporter.toXlsx(report(), appointment(), "套餐", "门店", List.of());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            String all = dump(wb.getSheet("体检报告"));
            assertThat(all).contains("本报告暂无录入结果");
        }
    }

    @Test
    @DisplayName("下载文件名带报告号与体检人")
    void fileName() {
        assertThat(exporter.recommendedFileName(report(), appointment()))
                .isEqualTo("RPT20261207001-张三-体检报告.xlsx");
    }

    /* ==================== 数据 ==================== */

    private static ReportEntity report() {
        ReportEntity r = new ReportEntity();
        r.setId(1L);
        r.setReportNo("RPT20261207001");
        r.setConclusion("共 1 项结果偏离参考范围,建议复查肝功能。");
        r.setAdvice("避免饮酒,1 个月后复查。");
        r.setExamDoctor("王医生");
        r.setGeneratedTime(LocalDateTime.of(2026, 12, 7, 15, 30));
        return r;
    }

    private static AppointmentEntity appointment() {
        AppointmentEntity a = new AppointmentEntity();
        a.setId(1L);
        a.setApptNo("AP20261207001");
        a.setMemberName("张三");
        a.setExamDate(LocalDate.of(2026, 12, 7));
        return a;
    }

    private static List<ReportItemEntity> items() {
        List<ReportItemEntity> list = new ArrayList<>();
        list.add(item(1, "血常规", "白细胞计数", "5.6", "×10⁹/L", "4.0-10.0",
                ReportItemAnalyzer.NORMAL, 0));
        list.add(item(2, "血常规", "谷丙转氨酶", "58", "U/L", "7-40",
                ReportItemAnalyzer.HIGH, 1));
        return list;
    }

    private static ReportItemEntity item(int sort, String group, String name, String value,
                                         String unit, String range, int flag, long id) {
        ReportItemEntity e = new ReportItemEntity();
        e.setId(id);
        e.setSort(sort);
        e.setGroupName(group);
        e.setItemName(name);
        e.setResultValue(value);
        e.setUnit(unit);
        e.setRefRange(range);
        e.setAbnormalFlag(flag);
        return e;
    }

    /* ==================== 读回工具 ==================== */

    private static String cell(Sheet sheet, int rowIndex, int col) {
        Row row = sheet.getRow(rowIndex);
        if (row == null) {
            return null;
        }
        Cell cell = row.getCell(col);
        return cell == null ? null : cell.getStringCellValue();
    }

    private static Row findRow(Sheet sheet, String keyword) {
        for (int i = 0; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            if (row == null) {
                continue;
            }
            for (int c = 0; c < 6; c++) {
                Cell cell = row.getCell(c);
                if (cell != null && cell.toString().contains(keyword)) {
                    return row;
                }
            }
        }
        return null;
    }

    private static String dump(Sheet sheet) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            if (row == null) {
                continue;
            }
            for (int c = 0; c < 6; c++) {
                Cell cell = row.getCell(c);
                if (cell != null) {
                    sb.append(cell).append('|');
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
