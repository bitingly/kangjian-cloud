package com.kangjian.cloud.report.service;

import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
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
import static org.mockito.Mockito.verify;

/**
 * 「完成体检 → 生成报告」的编排逻辑。
 * <p>
 * 只测该做/不该做的判断:没签到拒绝、没检查项拒绝、已出过报告直接返回、
 * 正常路径下明细条数与预约状态回写。结果值本身由 ReportValueFactory 的用例覆盖。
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
    @DisplayName("正常路径:生成报告 + 明细 + 回写预约/排队状态")
    void generate_success() {
        given(appointmentMapper.selectById(100L)).willReturn(appt());
        given(reportMapper.selectOne(any())).willReturn(null);
        CheckinEntity checkin = new CheckinEntity();
        checkin.setId(11L);
        given(checkinMapper.selectOne(any())).willReturn(checkin);
        given(packageMapper.selectItemsByPackageId(5L)).willReturn(items());
        given(examRecordMapper.selectOne(any())).willReturn(null);
        // MyBatis-Plus 的 insert 会回填自增 id,这里手工模拟
        given(reportMapper.insert(any(ReportEntity.class))).willAnswer(inv -> {
            inv.<ReportEntity>getArgument(0).setId(99L);
            return 1;
        });

        ReportGenerateService.GenerateResult r = service.generate(100L, 1L);

        assertThat(r.reportNo()).isEqualTo("RPT20261202001");
        assertThat(r.itemCount()).isEqualTo(3);
        assertThat(r.alreadyExisted()).isFalse();

        // 三行明细,且序号从 1 连续
        ArgumentCaptor<ReportItemEntity> captor = ArgumentCaptor.forClass(ReportItemEntity.class);
        verify(reportItemMapper, org.mockito.Mockito.times(3)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(ReportItemEntity::getSort).containsExactly(1, 2, 3);
        assertThat(captor.getAllValues()).extracting(ReportItemEntity::getReportId).containsOnly(99L);

        // 预约置为已完成
        ArgumentCaptor<AppointmentEntity> apptCaptor = ArgumentCaptor.forClass(AppointmentEntity.class);
        verify(appointmentMapper).updateById(apptCaptor.capture());
        assertThat(apptCaptor.getValue().getStatus()).isEqualTo(1);

        // 体检记录被创建
        verify(examRecordMapper).insert(any(ExamRecordEntity.class));
    }

    @Test
    @DisplayName("幂等:已有报告时直接返回,不再写任何数据")
    void generate_idempotent() {
        given(appointmentMapper.selectById(100L)).willReturn(appt());
        ReportEntity existed = new ReportEntity();
        existed.setId(77L);
        existed.setReportNo("RPT20261202001");
        given(reportMapper.selectOne(any())).willReturn(existed);
        given(reportItemMapper.selectCount(any())).willReturn(4L);

        ReportGenerateService.GenerateResult r = service.generate(100L, 1L);

        assertThat(r.alreadyExisted()).isTrue();
        assertThat(r.reportId()).isEqualTo(77L);
        verify(reportMapper, never()).insert(any(ReportEntity.class));
        verify(reportItemMapper, never()).insert(any(ReportItemEntity.class));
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

    /* ==================== 结果值生成 ==================== */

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
