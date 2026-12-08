package com.kangjian.cloud.report.service;

import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.report.dto.ReportAuditDTO;
import com.kangjian.cloud.report.dto.ReportFillDTO;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import com.kangjian.cloud.report.mapper.ReportItemMapper;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.report.support.ReportItemAnalyzer;
import com.kangjian.cloud.report.vo.ReportFillVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 录入服务的单元测试。
 *
 * <p>要钉住的四条业务规则:
 * <ol>
 *   <li><b>清单以报告自己的明细行为准</b> —— 套餐改组不影响已出的报告;</li>
 *   <li>异常标记由后端按参考范围算,前端只能提交结果值;</li>
 *   <li>只能写入本报告清单里的行(防越权塞项);</li>
 *   <li>已审核的报告不能再改,成了报告就是留档凭证。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class ReportFillServiceTest {

    @Mock private ReportMapper reportMapper;
    @Mock private ReportItemMapper reportItemMapper;
    @Mock private AppointmentMapper appointmentMapper;
    @Mock private PackageMapper packageMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private ExamRecordMapper examRecordMapper;

    @InjectMocks private ReportFillService service;

    /* ==================== 读取 ==================== */

    @Test
    @DisplayName("录入清单:未填的项也要出现,已填的项带出结果")
    void fillListIncludesUnfilledItems() {
        stubLoad(1, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL),
                row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", null, ReportItemAnalyzer.NORMAL)));

        ReportFillVO vo = service.fillList(1L);

        assertThat(vo.getTotalCount()).isEqualTo(2);
        assertThat(vo.getFilledCount()).isEqualTo(1);
        assertThat(vo.getReportNo()).isEqualTo("RPT20261207001");
        assertThat(vo.getMemberName()).isEqualTo("张三");
        assertThat(vo.getGroups()).hasSize(2);

        var firstGroup = vo.getGroups().get(0);
        assertThat(firstGroup.getItemCount()).isEqualTo(1);
        assertThat(firstGroup.getFilledCount()).isEqualTo(1);
        assertThat(firstGroup.getItems().get(0).getResultValue()).isEqualTo("5.6");

        // 第二组一项都没填
        var secondGroup = vo.getGroups().get(1);
        assertThat(secondGroup.getItems().get(0).getResultValue()).isNull();
        assertThat(secondGroup.getFilledCount()).isZero();
    }

    /**
     * P0-1 的核心回归:清单来自报告自己的明细行,套餐怎么改都不影响。
     * 旧实现实时查套餐,这里只要让套餐查询"返回完全不同的项"就能钉住。
     */
    @Test
    @DisplayName("套餐改组不影响已出报告:清单只认报告自己的明细行")
    void fillListIgnoresCurrentPackageConfig() {
        // 报告里有 3 项(其中「白细胞计数」在套餐里已经不存在了)
        stubLoad(1, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL),
                row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", "58", ReportItemAnalyzer.HIGH),
                row(103L, 3L, "尿常规", "尿蛋白", "阴性", "阴性", ReportItemAnalyzer.NORMAL)));

        ReportFillVO vo = service.fillList(1L);

        // 关键:仍然是报告自己的 3 项,套餐配置完全被忽略
        assertThat(vo.getTotalCount()).isEqualTo(3);
        assertThat(vo.getGroups()).hasSize(3);
        assertThat(vo.getGroups().stream()
                .flatMap(g -> g.getItems().stream())
                .map(i -> i.getItemName()))
                .containsExactly("白细胞计数", "谷丙转氨酶", "尿蛋白");
        // 关键:根本不查套餐当前配置
        verify(packageMapper, never()).selectItemDetailsByPackageId(any());
    }

    /* ==================== 保存 ==================== */

    @Test
    @DisplayName("保存:异常标记由后端按快照参考范围算,不采信前端")
    void saveComputesAbnormalFlag() {
        stubLoad(1, List.of(
                        row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL),
                        row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", null, ReportItemAnalyzer.NORMAL)),
                2, List.of(
                        row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL),
                        row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", "58", ReportItemAnalyzer.HIGH)));

        ReportFillVO vo = service.save(1L, dto(
                result(101L, "5.6"),          // 正常
                result(102L, "58")));         // 参考 7-40 → 偏高

        // 按行更新,不是删了重插
        ArgumentCaptor<ReportItemEntity> captor = ArgumentCaptor.forClass(ReportItemEntity.class);
        verify(reportItemMapper, times(2)).updateById(captor.capture());

        List<ReportItemEntity> rows = captor.getAllValues();
        assertThat(rows.get(0).getId()).isEqualTo(101L);
        assertThat(rows.get(0).getResultValue()).isEqualTo("5.6");
        assertThat(rows.get(0).getAbnormalFlag()).isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(rows.get(1).getId()).isEqualTo(102L);
        assertThat(rows.get(1).getResultValue()).isEqualTo("58");
        assertThat(rows.get(1).getAbnormalFlag()).isEqualTo(ReportItemAnalyzer.HIGH);

        // 绝不能删明细行:删了没填的项,清单就少了几项
        verify(reportItemMapper, never()).delete(any());
        verify(reportItemMapper, never()).insert(any(ReportItemEntity.class));

        // 两项都填满 → 待审核
        assertThat(vo.getExamStatus()).isEqualTo(2);
    }

    @Test
    @DisplayName("保存:没提交的项保持原样,清单不会被删短")
    void saveKeepsUnsubmittedRows() {
        stubLoad(1, List.of(
                        row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL),
                        row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", null, ReportItemAnalyzer.NORMAL)),
                1, List.of(
                        row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL),
                        row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", null, ReportItemAnalyzer.NORMAL)));

        // 只提交第一项
        ReportFillVO vo = service.save(1L, dto(result(101L, "5.6")));

        // 只更新了一行,第二行原样保留
        verify(reportItemMapper, times(1)).updateById(any(ReportItemEntity.class));
        // 清单仍然是 2 项
        assertThat(vo.getTotalCount()).isEqualTo(2);
        // 只填了 1 项 → 录入中
        assertThat(vo.getExamStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("并发覆盖:乐观锁版本过期 → 拒绝写入,提示刷新而不是静默覆盖")
    void saveRejectsConcurrentOverwrite() {
        stubLoad(1, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL)));
        // 模拟"另一位医生已经先提交了":乐观锁条件 WHERE version=0 匹配不到行
        given(examRecordMapper.updateById(any(ExamRecordEntity.class))).willReturn(0);

        assertThatThrownBy(() -> service.save(1L, dto(result(101L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已被他人修改");

        // 关键:写回时必须显式带上读到的 version,否则乐观锁根本不生效(MP 对 null 会跳过检查)
        ArgumentCaptor<ExamRecordEntity> captor = ArgumentCaptor.forClass(ExamRecordEntity.class);
        verify(examRecordMapper).updateById(captor.capture());
        assertThat(captor.getValue().getVersion()).isZero();
    }

    @Test
    @DisplayName("一条都不填:状态回到未开始")
    void nothingFilledResetsToNotStarted() {
        stubLoad(1, List.of(
                        row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL)),
                0, List.of(
                        row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL)));

        ReportFillVO vo = service.save(1L, dto(result(101L, "")));

        assertThat(vo.getExamStatus()).isZero();
    }

    @Test
    @DisplayName("提交不属于本报告的行:拒绝,防止报告里凭空多出一项")
    void rejectsForeignRow() {
        stubLoad(1, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL)));

        assertThatThrownBy(() -> service.save(1L, dto(result(999L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不属于该报告");

        verify(reportItemMapper, never()).updateById(any(ReportItemEntity.class));
        verify(reportItemMapper, never()).insert(any(ReportItemEntity.class));
    }

    @Test
    @DisplayName("同一行重复提交:拒绝")
    void rejectsDuplicateRow() {
        stubLoad(1, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL)));

        assertThatThrownBy(() -> service.save(1L, dto(result(101L, "5.6"), result(101L, "6.0"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("重复提交");
    }

    @Test
    @DisplayName("已审核的报告不能再改")
    void rejectsSaveWhenAudited() {
        stubLoad(3, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL)));

        assertThatThrownBy(() -> service.save(1L, dto(result(101L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已审核");

        verify(reportItemMapper, never()).updateById(any(ReportItemEntity.class));
    }

    @Test
    @DisplayName("报告没有清单:拒绝录入(而不是生成一份空报告)")
    void rejectsWhenNoItems() {
        stubLoad(1, List.of());

        assertThatThrownBy(() -> service.save(1L, dto(result(101L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("没有检查项目清单");
    }

    /* ==================== 审核 ==================== */

    @Test
    @DisplayName("审核:写结论与医生,体检记录置为已审核,统计异常项")
    void auditWritesConclusionAndLocks() {
        stubLoad(2, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL),
                row(102L, 2L, "肝功能", "谷丙转氨酶", "7-40", "58", ReportItemAnalyzer.HIGH)));

        ReportAuditDTO dto = new ReportAuditDTO();
        dto.setConclusion("1 项异常,建议复查肝功能");
        dto.setAdvice("避免饮酒");
        dto.setExamDoctor("王医生");

        service.audit(1L, dto, 99L);

        ArgumentCaptor<ReportEntity> reportCaptor = ArgumentCaptor.forClass(ReportEntity.class);
        verify(reportMapper).updateById(reportCaptor.capture());
        assertThat(reportCaptor.getValue().getConclusion()).contains("复查肝功能");
        assertThat(reportCaptor.getValue().getExamDoctor()).isEqualTo("王医生");

        ArgumentCaptor<ExamRecordEntity> examCaptor = ArgumentCaptor.forClass(ExamRecordEntity.class);
        verify(examRecordMapper).updateById(examCaptor.capture());
        assertThat(examCaptor.getValue().getStatus()).isEqualTo(3);
        assertThat(examCaptor.getValue().getAbnormalCount()).isEqualTo(1);
        assertThat(examCaptor.getValue().getAuditBy()).isEqualTo(99L);
    }

    @Test
    @DisplayName("一项结果都没有时不允许审核出报告")
    void auditRequiresAtLeastOneResult() {
        stubLoad(2, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", null, ReportItemAnalyzer.NORMAL)));

        ReportAuditDTO dto = new ReportAuditDTO();
        dto.setConclusion("未见异常");

        assertThatThrownBy(() -> service.audit(1L, dto, 99L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("还没有录入任何检查结果");

        verify(reportMapper, never()).updateById(any(ReportEntity.class));
    }

    @Test
    @DisplayName("重复审核被拒绝")
    void auditTwiceRejected() {
        stubLoad(3, List.of(
                row(101L, 1L, "血常规", "白细胞计数", "4.0-10.0", "5.6", ReportItemAnalyzer.NORMAL)));

        assertThatThrownBy(() -> service.audit(1L, new ReportAuditDTO(), 99L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("请勿重复提交");
    }

    /* ==================== 数据 ==================== */

    private void stubLoad(int examStatus, List<ReportItemEntity> existing) {
        stubLoad(examStatus, existing, examStatus, existing);
    }

    /**
     * @param examStatus       保存前体检记录的状态
     * @param examStatusAfter  保存后再读库时的状态(save 返回前会重新 load 一次)
     * @param existingAfter    保存后再读库时的明细
     */
    private void stubLoad(int examStatus, List<ReportItemEntity> existing,
                          int examStatusAfter, List<ReportItemEntity> existingAfter) {        ReportEntity report = new ReportEntity();
        report.setId(1L);
        report.setReportNo("RPT20261207001");
        report.setAppointmentId(10L);
        report.setExamRecordId(20L);
        given(reportMapper.selectById(1L)).willReturn(report);

        AppointmentEntity appt = new AppointmentEntity();
        appt.setId(10L);
        appt.setApptNo("AP20261207001");
        appt.setMemberName("张三");
        appt.setPackageId(5L);
        appt.setStoreId(7L);
        appt.setExamDate(LocalDate.of(2026, 12, 7));
        given(appointmentMapper.selectById(10L)).willReturn(appt);

        ExamRecordEntity exam = new ExamRecordEntity();
        exam.setId(20L);
        exam.setStatus(examStatus);
        exam.setVersion(0);             // 库里读出来的版本号,写回时必须带上

        ExamRecordEntity examAfter = new ExamRecordEntity();
        examAfter.setId(20L);
        examAfter.setStatus(examStatusAfter);
        examAfter.setVersion(examStatusAfter == examStatus ? 0 : 1);
        // 第一次 load 是保存前,第二次是保存后重读
        given(examRecordMapper.selectById(20L)).willReturn(exam, examAfter);

        // 默认"更新成功"(影响 1 行)。用 lenient 是因为只读用例(fillList)压根不会调它,
        //   严格模式下会被判成多余打桩。并发冲突的用例会在本方法之后再覆盖成 0。
        lenient().when(examRecordMapper.updateById(any(ExamRecordEntity.class))).thenReturn(1);

        given(reportItemMapper.selectList(any())).willReturn(existing, existingAfter);

        PackageEntity pkg = new PackageEntity();
        pkg.setId(5L);
        pkg.setName("入职体检套餐");
        lenient().when(packageMapper.selectById(5L)).thenReturn(pkg);

        StoreEntity store = new StoreEntity();
        store.setId(7L);
        store.setName("康检云体检中心");
        lenient().when(storeMapper.selectById(7L)).thenReturn(store);
    }

    /** 一行已固化的报告明细 */
    private static ReportItemEntity row(Long rowId, Long itemId, String groupName, String itemName,
                                        String refRange, String value, int flag) {
        ReportItemEntity e = new ReportItemEntity();
        e.setId(rowId);
        e.setItemId(itemId);
        e.setGroupName(groupName);
        e.setItemName(itemName);
        e.setRefRange(refRange);
        e.setResultType(1);
        e.setResultValue(value);
        e.setAbnormalFlag(flag);
        return e;
    }

    private static ReportFillDTO dto(ReportFillDTO.ItemResult... items) {
        ReportFillDTO dto = new ReportFillDTO();
        dto.setItems(List.of(items));
        return dto;
    }

    private static ReportFillDTO.ItemResult result(Long rowId, String value) {
        ReportFillDTO.ItemResult r = new ReportFillDTO.ItemResult();
        r.setRowId(rowId);
        r.setResultValue(value);
        return r;
    }
}
