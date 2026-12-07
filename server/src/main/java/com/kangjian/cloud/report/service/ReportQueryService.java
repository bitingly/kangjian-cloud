package com.kangjian.cloud.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import com.kangjian.cloud.report.mapper.ReportItemMapper;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.report.support.ReportItemAnalyzer;
import com.kangjian.cloud.report.vo.ReportDetailVO;
import com.kangjian.cloud.report.vo.ReportItemVO;
import com.kangjian.cloud.report.vo.ReportVO;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 我的体检报告。所有查询都带 customer_id,防越权。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportQueryService {

    private final ReportMapper reportMapper;
    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;
    private final ReportItemMapper reportItemMapper;
    private final ExamRecordMapper examRecordMapper;

    /** 体检记录状态:0 未开始 / 1 录入中 / 2 待审核 / 3 已审核 */
    private static final int EXAM_NOT_STARTED = 0;
    private static final int EXAM_FILLING = 1;
    private static final int EXAM_PENDING_AUDIT = 2;
    static final int EXAM_AUDITED = 3;

    /**
     * 报告状态文字。
     *
     * <p>只看 {@code app_exam_record.status} 一个来源:录入 / 审核推进到哪一步就是哪个状态。
     * {@code app_report.status} 那套"待上传 / 已上传"的语义随 PDF 下线一起废弃了 ——
     * 两套状态并存的时候,页面到底显示哪个全凭实现者记得改哪一处,迟早对不上。
     *
     * <p>体检记录缺失(极早期数据)按未开始处理,不编一个"已完成"骗用户。
     */
    static String statusText(Integer examStatus) {
        int status = examStatus == null ? EXAM_NOT_STARTED : examStatus;
        return switch (status) {
            case EXAM_FILLING -> "录入中";
            case EXAM_PENDING_AUDIT -> "待审核";
            case EXAM_AUDITED -> "已审核";
            default -> "未开始";
        };
    }

    private static Integer statusCode(Integer examStatus) {
        return examStatus == null ? EXAM_NOT_STARTED : examStatus;
    }

    public List<ReportVO> list() {
        Long customerId = UserContext.getUserId();

        List<ReportEntity> reports = reportMapper.selectList(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getCustomerId, customerId)
                .orderByDesc(ReportEntity::getId));
        if (reports.isEmpty()) {
            return Collections.emptyList();
        }

        // 批量查 预约(取体检日期/体检人/套餐)、套餐名、体检记录状态,避免 N+1
        Set<Long> apptIds = reports.stream().map(ReportEntity::getAppointmentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, AppointmentEntity> apptMap = apptIds.isEmpty() ? Collections.emptyMap()
                : appointmentMapper.selectBatchIds(apptIds).stream()
                        .collect(Collectors.toMap(AppointmentEntity::getId, a -> a));

        Set<Long> pkgIds = apptMap.values().stream().map(AppointmentEntity::getPackageId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> pkgNames = pkgIds.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectBatchIds(pkgIds).stream()
                        .collect(Collectors.toMap(PackageEntity::getId, PackageEntity::getName));

        Map<Long, ExamRecordEntity> examMap = examsOf(reports);

        return reports.stream()
                .map(r -> toVO(r, apptMap.get(r.getAppointmentId()), pkgNames, examMap.get(r.getExamRecordId())))
                .toList();
    }

    public ReportDetailVO detail(Long id) {
        Long customerId = UserContext.getUserId();

        ReportEntity r = reportMapper.selectOne(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getId, id)
                .eq(ReportEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (r == null) {
            throw new BizException("报告不存在");
        }

        AppointmentEntity appt = r.getAppointmentId() == null ? null
                : appointmentMapper.selectById(r.getAppointmentId());
        String packageName = null;
        if (appt != null && appt.getPackageId() != null) {
            PackageEntity pkg = packageMapper.selectById(appt.getPackageId());
            packageName = pkg == null ? null : pkg.getName();
        }

        List<ReportItemEntity> rows = reportItemMapper.selectList(
                new LambdaQueryWrapper<ReportItemEntity>()
                        .eq(ReportItemEntity::getReportId, r.getId())
                        .orderByAsc(ReportItemEntity::getSort));
        List<ReportItemVO> items = rows.stream().map(ReportQueryService::toItemVO).toList();

        ExamRecordEntity exam = r.getExamRecordId() == null ? null
                : examRecordMapper.selectById(r.getExamRecordId());
        Integer examStatus = exam == null ? null : exam.getStatus();
        boolean audited = Integer.valueOf(EXAM_AUDITED).equals(examStatus);

        // 已审核才对外展示明细与结论:审核前的结果属于"草稿",
        // 给客户看到半成品比看不到更糟
        int abnormalCount = audited ? (int) items.stream()
                .filter(i -> Boolean.TRUE.equals(i.getAbnormal())).count() : 0;

        return ReportDetailVO.builder()
                .id(r.getId())
                .reportNo(r.getReportNo())
                .packageName(packageName)
                .customerName(appt == null ? null : appt.getMemberName())
                .examDate(appt == null || appt.getExamDate() == null ? null : appt.getExamDate().toString())
                .status(statusText(examStatus))
                .statusCode(statusCode(examStatus))
                .generatedTime(r.getGeneratedTime() == null ? null : r.getGeneratedTime().toString())
                .conclusion(audited ? r.getConclusion() : null)
                .advice(audited ? r.getAdvice() : null)
                .examDoctor(audited ? r.getExamDoctor() : null)
                .abnormalCount(abnormalCount)
                .totalCount(items.size())
                .audited(audited)
                .items(audited ? items : Collections.emptyList())
                .build();
    }

    private static ReportItemVO toItemVO(ReportItemEntity e) {
        int flag = e.getAbnormalFlag() == null ? ReportItemAnalyzer.NORMAL : e.getAbnormalFlag();
        return ReportItemVO.builder()
                .groupName(e.getGroupName())
                .name(e.getItemName())
                .result(e.getResultValue())
                .unit(e.getUnit())
                .refRange(e.getRefRange())
                .abnormal(flag != ReportItemAnalyzer.NORMAL)
                .abnormalText(ReportItemAnalyzer.flagText(flag))
                .suggestion(e.getDoctorAdvice())
                .build();
    }

    /** 导出 / 下载用:校验归属后返回报告实体(审核条件由 ReportExportService 判断) */
    public ReportEntity getOwnedReport(Long id) {
        Long customerId = UserContext.getUserId();
        ReportEntity r = reportMapper.selectOne(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getId, id)
                .eq(ReportEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (r == null) {
            throw new BizException("报告不存在");
        }
        return r;
    }

    /** 批量取体检记录(状态 + 异常数):报告列表一次查完,不逐行查 */
    private Map<Long, ExamRecordEntity> examsOf(List<ReportEntity> reports) {
        Set<Long> examIds = reports.stream().map(ReportEntity::getExamRecordId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (examIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return examRecordMapper.selectBatchIds(examIds).stream()
                .collect(Collectors.toMap(ExamRecordEntity::getId, Function.identity(), (a, b) -> a));
    }

    private static ReportVO toVO(ReportEntity r, AppointmentEntity appt, Map<Long, String> pkgNames,
                                 ExamRecordEntity exam) {
        Integer examStatus = exam == null ? null : exam.getStatus();
        return ReportVO.builder()
                .id(r.getId())
                .reportNo(r.getReportNo())
                .packageName(appt == null ? null : pkgNames.get(appt.getPackageId()))
                .customerName(appt == null ? null : appt.getMemberName())
                .examDate(appt == null ? null : appt.getExamDate())
                .status(statusText(examStatus))
                .statusCode(statusCode(examStatus))
                .abnormalCount(exam == null ? null : exam.getAbnormalCount())
                .generatedTime(r.getGeneratedTime() == null ? null : r.getGeneratedTime().toString())
                .build();
    }
}
