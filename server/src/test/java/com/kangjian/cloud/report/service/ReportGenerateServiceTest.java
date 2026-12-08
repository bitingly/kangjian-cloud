package com.kangjian.cloud.report.service;

import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import com.kangjian.cloud.report.mapper.ReportItemMapper;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.report.support.ReportValueFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 「完成体检 → 生成报告」的编排逻辑。
 * <p>
 * 只测该做/不该做的判断:没签到拒绝、没检查项拒绝、已出过报告直接返回、
 * 正常路径只建报告记录并回写预约状态。<b>不生成报告明细(app_report_item)</b>——
 * 明细由医生在 MIS 录入,本服务只负责把待录入的报告单建出来。
 * <p>
 * 末尾一组用例覆盖 {@link ReportValueFactory} —— 该类已停用、不参与报告生成,
 * 用例保留只为防止这段休眠代码被改坏或误接回链路。
 */
@ExtendWith(MockitoExtension.class)
class ReportGenerateServiceTest {

    @Mock private AppointmentMapper appointmentMapper;
    @Mock private CheckinMapper checkinMapper;
    @Mock private PackageMapper packageMapper;
    @Mock private ReportMapper reportMapper;
    @Mock private ReportItemMapper reportItemMapper;
    @Mock private ExamRecordMapper examRecordMapper;

    @InjectMocks private ReportGenerateService service;

    private AppointmentEntity appt() {
        AppointmentEntity a = new AppointmentEntity();
        a.setId(100L);
        a.setApptNo("AP20261202001");
        a.setCustomerId(7L);
        a.setPackageId(5L);
        a.setMemberName("张三");
        a.setExamDate(LocalDate.now());
        a.setStatus(0);
        return a;
    }

    private List<PackageItemVo> items() {
        return List.of(
                new PackageItemVo("一般检查", "身高", "cm", "—"),
                new PackageItemVo("一般检查", "血压", "mmHg", "90-140/60-90"),
                new PackageItemVo("血液检查", "谷丙转氨酶", "U/L", "7-40"));
    }

    @Test
    @DisplayName("正常路径:生成报告 + 固化录入清单 + 回写预约/排队状态")
    void generate_success() {
        given(appointmentMapper.selectById(100L)).willReturn(appt());
        given(reportMapper.selectOne(any())).willReturn(null);
        CheckinEntity checkin = new CheckinEntity();
        checkin.setId(11L);
        given(checkinMapper.selectOne(any())).willReturn(checkin);
        given(packageMapper.selectItemsByPackageId(5L)).willReturn(items());
        given(packageMapper.selectItemDetailsByPackageId(5L)).willReturn(details());
        given(examRecordMapper.selectOne(any())).willReturn(null);
        // MyBatis-Plus 的 insert 会回填自增 id,这里手工模拟
        given(reportMapper.insert(any(ReportEntity.class))).willAnswer(inv -> {
            inv.<ReportEntity>getArgument(0).setId(99L);
            return 1;
        });

        ReportGenerateService.GenerateResult r = service.generate(100L, 1L);

        assertThat(r.reportNo()).isEqualTo("RPT20261202001");
        assertThat(r.reportId()).isEqualTo(99L);
        assertThat(r.alreadyExisted()).isFalse();

        // 预约置为已完成
        ArgumentCaptor<AppointmentEntity> apptCaptor = ArgumentCaptor.forClass(AppointmentEntity.class);
        verify(appointmentMapper).updateById(apptCaptor.capture());
        assertThat(apptCaptor.getValue().getStatus()).isEqualTo(1);

        // 体检记录被创建
        verify(examRecordMapper).insert(any(ExamRecordEntity.class));

        // 关键:录入清单在生成时就固化成明细行,结果值留空等医生录入
        ArgumentCaptor<ReportItemEntity> itemCaptor = ArgumentCaptor.forClass(ReportItemEntity.class);
        verify(reportItemMapper, times(3)).insert(itemCaptor.capture());
        List<ReportItemEntity> rows = itemCaptor.getAllValues();
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getReportId()).isEqualTo(99L);
            assertThat(row.getResultValue()).isNull();      // 还没录入
            assertThat(row.getAbnormalFlag()).isZero();
        });
        // 参考范围是快照
        assertThat(rows.get(2).getItemName()).isEqualTo("谷丙转氨酶");
        assertThat(rows.get(2).getRefRange()).isEqualTo("7-40");
        // sort 从 0 连续递增
        assertThat(rows).extracting(ReportItemEntity::getSort).containsExactly(0, 1, 2);
    }

    /** 录入清单固化用的明细项(带 itemId / resultType) */
    private List<PackageItemDetailVo> details() {
        PackageItemDetailVo a = new PackageItemDetailVo();
        a.setItemId(1L);
        a.setGroupName("一般检查");
        a.setItemName("身高");
        a.setUnit("cm");
        a.setRefRange("—");
        a.setResultType(1);

        PackageItemDetailVo b = new PackageItemDetailVo();
        b.setItemId(2L);
        b.setGroupName("一般检查");
        b.setItemName("血压");
        b.setUnit("mmHg");
        b.setRefRange("90-140/60-90");
        b.setResultType(1);

        PackageItemDetailVo c = new PackageItemDetailVo();
        c.setItemId(3L);
        c.setGroupName("血液检查");
        c.setItemName("谷丙转氨酶");
        c.setUnit("U/L");
        c.setRefRange("7-40");
        c.setResultType(1);

        return List.of(a, b, c);
    }

    @Test
    @DisplayName("幂等:已有报告时直接返回,不再写任何数据")
    void generate_idempotent() {
        given(appointmentMapper.selectById(100L)).willReturn(appt());
        ReportEntity existed = new ReportEntity();
        existed.setId(77L);
        existed.setReportNo("RPT20261202001");
        given(reportMapper.selectOne(any())).willReturn(existed);

        ReportGenerateService.GenerateResult r = service.generate(100L, 1L);

        assertThat(r.alreadyExisted()).isTrue();
        assertThat(r.reportId()).isEqualTo(77L);
        verify(reportMapper, never()).insert(any(ReportEntity.class));
        verify(appointmentMapper, never()).updateById(any(AppointmentEntity.class));
    }

    @Test
    @DisplayName("没签到:拒绝出报告")
    void generate_rejectWhenNotCheckedIn() {
        given(appointmentMapper.selectById(100L)).willReturn(appt());
        given(reportMapper.selectOne(any())).willReturn(null);
        given(checkinMapper.selectOne(any())).willReturn(null);

        assertThatThrownBy(() -> service.generate(100L, 1L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("还没有签到");
        verify(reportMapper, never()).insert(any(ReportEntity.class));
    }

    @Test
    @DisplayName("套餐没有检查项:拒绝出报告,不留空壳")
    void generate_rejectWhenNoItems() {
        given(appointmentMapper.selectById(100L)).willReturn(appt());
        given(reportMapper.selectOne(any())).willReturn(null);
        given(checkinMapper.selectOne(any())).willReturn(new CheckinEntity());
        given(packageMapper.selectItemsByPackageId(5L)).willReturn(List.of());

        assertThatThrownBy(() -> service.generate(100L, 1L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("未配置检查项目");
        verify(reportMapper, never()).insert(any(ReportEntity.class));
    }

    @Test
    @DisplayName("预约不存在:直接报错")
    void generate_rejectWhenAppointmentMissing() {
        given(appointmentMapper.selectById(anyLong())).willReturn(null);

        assertThatThrownBy(() -> service.generate(999L, 1L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("预约不存在");
    }

    /* ==================== 结果值生成(已停用,不参与报告生成) ==================== */

    @Test
    @DisplayName("血压按收缩压/舒张压格式输出")
    void valueFactory_bloodPressure() {
        ReportValueFactory.Sample s = ReportValueFactory.sample("血压", "90-140/60-90", false, new Random(1));
        assertThat(s.value()).matches("\\d+/\\d+");
        assertThat(s.abnormal()).isFalse();

        ReportValueFactory.Sample bad = ReportValueFactory.sample("血压", "90-140/60-90", true, new Random(1));
        assertThat(bad.abnormalFlag()).isEqualTo(1);
        assertThat(bad.advice()).isNotBlank();
    }

    @Test
    @DisplayName("数值项落在参考区间内,异常项落在区间外")
    void valueFactory_numericRange() {
        ReportValueFactory.Sample normal = ReportValueFactory.sample("谷丙转氨酶", "7-40", false, new Random(2));
        double v = Double.parseDouble(normal.value());
        assertThat(v).isBetween(7.0, 40.0);

        ReportValueFactory.Sample bad = ReportValueFactory.sample("谷丙转氨酶", "7-40", true, new Random(2));
        double b = Double.parseDouble(bad.value());
        assertThat(b < 7 || b > 40).isTrue();
    }

    @Test
    @DisplayName("定性项:正常给阴性/未见异常,异常给阳性")
    void valueFactory_qualitative() {
        assertThat(ReportValueFactory.sample("尿常规", "阴性", false, new Random(3)).value()).isEqualTo("阴性");
        assertThat(ReportValueFactory.sample("胸片", "未见异常", false, new Random(3)).value()).isEqualTo("未见异常");

        ReportValueFactory.Sample bad = ReportValueFactory.sample("尿常规", "阴性", true, new Random(3));
        assertThat(bad.value()).isEqualTo("阳性");
        assertThat(bad.abnormalFlag()).isEqualTo(3);
    }

    @Test
    @DisplayName("一份报告最多 2 项异常")
    void valueFactory_maxTwoAbnormal() {
        List<PackageItemVo> many = List.of(
                new PackageItemVo("a", "谷丙转氨酶", "U/L", "7-40"),
                new PackageItemVo("a", "血糖", "mmol/L", "3.9-6.1"),
                new PackageItemVo("a", "总胆固醇", "mmol/L", "2.8-5.2"),
                new PackageItemVo("a", "尿酸", "μmol/L", "208-428"),
                new PackageItemVo("a", "血红蛋白", "g/L", "115-150"));
        List<ReportValueFactory.Sample> samples = ReportValueFactory.samples(many, new Random(42));
        long abnormal = samples.stream().filter(ReportValueFactory.Sample::abnormal).count();
        assertThat(abnormal).isLessThanOrEqualTo(2);
        assertThat(samples).hasSize(5);
    }
}
