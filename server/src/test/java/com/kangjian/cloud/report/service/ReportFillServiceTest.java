package com.kangjian.cloud.report.service;

import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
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
 *   <li>清单以套餐配置为准 —— 一项没填也要把该项列出来;</li>
 *   <li>异常标记由后端按参考范围算,前端只能提交结果值;</li>
 *   <li>只能写入本套餐内的项目(防越权塞项);</li>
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
        stubLoad(2, List.of(saved(1L, "白细胞计数", "5.6", ReportItemAnalyzer.NORMAL)));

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

    /* ==================== 保存 ==================== */

    @Test
    @DisplayName("保存:异常标记由后端算,不采信前端;全量覆盖(先删后插)")
    void saveComputesAbnormalFlagAndOverwrites() {
        // 第二次 load 会重新读库:模拟"写完之后库里就是这两条、状态已推进到待审核"
        stubLoad(2, List.of(), 1, 2, List.of(
                saved(1L, "白细胞计数", "5.6", ReportItemAnalyzer.NORMAL),
                saved(2L, "谷丙转氨酶", "58", ReportItemAnalyzer.HIGH)));

        ReportFillVO vo = service.save(1L, dto(
                result(1L, "5.6"),          // 正常
                result(2L, "58")));         // 参考 7-40 → 偏高

        ArgumentCaptor<ReportItemEntity> captor = ArgumentCaptor.forClass(ReportItemEntity.class);
        verify(reportItemMapper, times(2)).insert(captor.capture());

        List<ReportItemEntity> rows = captor.getAllValues();
        assertThat(rows.get(0).getResultValue()).isEqualTo("5.6");
        assertThat(rows.get(0).getAbnormalFlag()).isEqualTo(ReportItemAnalyzer.NORMAL);
        assertThat(rows.get(1).getResultValue()).isEqualTo("58");
        assertThat(rows.get(1).getAbnormalFlag()).isEqualTo(ReportItemAnalyzer.HIGH);
        // 参考范围是快照:从套餐项取,不是前端传的
        assertThat(rows.get(1).getRefRange()).isEqualTo("7-40");

        // 全量覆盖:先清空这份报告的明细
        verify(reportItemMapper).delete(any());

        // 两项都填满 → 待审核
        assertThat(vo.getExamStatus()).isEqualTo(2);
    }

    @Test
    @DisplayName("并发覆盖:乐观锁版本过期 → 拒绝写入,提示刷新而不是静默覆盖")
    void saveRejectsConcurrentOverwrite() {
        stubLoad(2, List.of(), 1, 1, List.of());
        // 模拟"另一位医生已经先提交了":乐观锁条件 WHERE version=0 匹配不到行
        given(examRecordMapper.updateById(any(ExamRecordEntity.class))).willReturn(0);

        assertThatThrownBy(() -> service.save(1L, dto(result(1L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已被他人修改");

        // 关键:写回时必须显式带上读到的 version,否则乐观锁根本不生效(MP 对 null 会跳过检查)
        ArgumentCaptor<ExamRecordEntity> captor = ArgumentCaptor.forClass(ExamRecordEntity.class);
        verify(examRecordMapper).updateById(captor.capture());
        assertThat(captor.getValue().getVersion()).isZero();
    }

    @Test
    @DisplayName("部分填写:状态为录入中,不是待审核")
    void partialFillStaysFilling() {
        stubLoad(3, List.of(), 1, 1,
                List.of(saved(1L, "白细胞计数", "5.6", ReportItemAnalyzer.NORMAL)));

        ReportFillVO vo = service.save(1L, dto(result(1L, "5.6")));

        assertThat(vo.getExamStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("一条都不填:状态回到未开始")
    void nothingFilledResetsToNotStarted() {
        stubLoad(2, List.of(), 1, 0,
                List.of(saved(1L, "白细胞计数", "", ReportItemAnalyzer.NORMAL)));

        ReportFillVO vo = service.save(1L, dto(result(1L, "")));

        assertThat(vo.getExamStatus()).isZero();
    }

    @Test
    @DisplayName("提交不属于本套餐的检查项:拒绝,防止报告里凭空多出一项")
    void rejectsForeignItem() {
        stubLoad(2, List.of());

        assertThatThrownBy(() -> service.save(1L, dto(result(999L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不属于该套餐");

        verify(reportItemMapper, never()).insert(any(ReportItemEntity.class));
    }

    @Test
    @DisplayName("同一项重复提交:拒绝,而不是靠唯一索引在库里报错")
    void rejectsDuplicateItem() {
        stubLoad(2, List.of());

        assertThatThrownBy(() -> service.save(1L, dto(result(1L, "5.6"), result(1L, "6.0"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("重复提交");
    }

    @Test
    @DisplayName("已审核的报告不能再改")
    void rejectsSaveWhenAudited() {
        stubLoad(2, List.of(), 3);

        assertThatThrownBy(() -> service.save(1L, dto(result(1L, "5.6"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已审核");

        verify(reportItemMapper, never()).insert(any(ReportItemEntity.class));
    }

    /* ==================== 审核 ==================== */

    @Test
    @DisplayName("审核:写结论与医生,体检记录置为已审核,统计异常项")
    void auditWritesConclusionAndLocks() {
        stubLoad(2, List.of(
                saved(1L, "白细胞计数", "5.6", ReportItemAnalyzer.NORMAL),
                saved(2L, "谷丙转氨酶", "58", ReportItemAnalyzer.HIGH)), 2);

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
        stubLoad(2, List.of(), 2);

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
        stubLoad(2, List.of(saved(1L, "白细胞计数", "5.6", ReportItemAnalyzer.NORMAL)), 3);

        assertThatThrownBy(() -> service.audit(1L, new ReportAuditDTO(), 99L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("请勿重复提交");
    }

    /* ==================== 数据 ==================== */

    /** 套餐两项:血常规/白细胞(4.0-10.0)、肝功能/谷丙转氨酶(7-40) */
    private void stubLoad(int totalItems, List<ReportItemEntity> existing) {
        stubLoad(totalItems, existing, 1);
    }

    private void stubLoad(int totalItems, List<ReportItemEntity> existing, int examStatus) {
        stubLoad(totalItems, existing, examStatus, examStatus, existing);
    }

    /**
     * @param examStatus       保存前体检记录的状态
     * @param examStatusAfter  保存后再读库时的状态(save 返回前会重新 load 一次)
     * @param existingAfter    保存后再读库时的明细
     */
    private void stubLoad(int totalItems, List<ReportItemEntity> existing, int examStatus,
                          int examStatusAfter, List<ReportItemEntity> existingAfter) {
        ReportEntity report = new ReportEntity();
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

        PackageItemDetailVo a = new PackageItemDetailVo();
        a.setItemId(1L);
        a.setGroupId(100L);
        a.setGroupName("血常规");
        a.setItemName("白细胞计数");
        a.setUnit("×10⁹/L");
        a.setRefRange("4.0-10.0");
        a.setResultType(1);

        PackageItemDetailVo b = new PackageItemDetailVo();
        b.setItemId(2L);
        b.setGroupId(200L);
        b.setGroupName("肝功能");
        b.setItemName("谷丙转氨酶");
        b.setUnit("U/L");
        b.setRefRange("7-40");
        b.setResultType(1);

        given(packageMapper.selectItemDetailsByPackageId(5L))
                .willReturn(totalItems >= 3 ? List.of(a, b, a) : List.of(a, b));

        given(reportItemMapper.selectList(any())).willReturn(existing, existingAfter);

        PackageEntity pkg = new PackageEntity();
        pkg.setId(5L);
        pkg.setName("入职体检套餐");
        given(packageMapper.selectById(5L)).willReturn(pkg);

        StoreEntity store = new StoreEntity();
        store.setId(7L);
        store.setName("康检云体检中心");
        given(storeMapper.selectById(7L)).willReturn(store);
    }

    private static ReportItemEntity saved(Long itemId, String name, String value, int flag) {
        ReportItemEntity e = new ReportItemEntity();
        e.setItemId(itemId);
        e.setItemName(name);
        e.setResultValue(value);
        e.setAbnormalFlag(flag);
        return e;
    }

    private static ReportFillDTO dto(ReportFillDTO.ItemResult... items) {
        ReportFillDTO dto = new ReportFillDTO();
        dto.setItems(List.of(items));
        return dto;
    }

    private static ReportFillDTO.ItemResult result(Long itemId, String value) {
        ReportFillDTO.ItemResult r = new ReportFillDTO.ItemResult();
        r.setItemId(itemId);
        r.setResultValue(value);
        return r;
    }
}
