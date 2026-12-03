package com.kangjian.cloud.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import com.kangjian.cloud.report.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 完成体检 → 生成报告记录。
 * <p>
 * 这条链路以前是断的:签到之后没有任何入口能把"体检做完了"这件事落库,
 * app_report 里只有种子数据,用户走完整个流程也看不到自己的报告。
 * <p>
 * 现在的触发点是管理端叫号队列的"完成":排队状态置为已完成后调用本服务,
 * 一次事务里做三件事:
 * 1. 体检记录(app_exam_record)——报告的父记录,不存在就先建;
 * 2. 报告(app_report)——status=0 待上传,等管理端上传体检机构出具的 PDF 后才算完成;
 * 3. 回写预约状态(status=1 已完成)与排队状态(3 已完成)。
 * <p>
 * 注意:报告内容<b>一律以管理端上传的 PDF 原件为准</b>。系统【不再】生成任何检查项结果
 * (app_report_item 不再写入,历史表/实体/Mapper 保留仅为兼容旧数据),也不再拼文本 /
 * 生成 docx / PDF —— 报告原件由体检机构出具,管理端在 MIS「报告上传」页面把 PDF 传上来
 * (app_report.file_path 等五列),C 端下载的就是这份原件。
 * <p>
 * 幂等:uk_report_exam(一次体检只出一份报告)。已经生成过就直接返回原报告,
 * 并发两次也只会有一份,另一个走 DuplicateKeyException 回查。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportGenerateService {

    private final AppointmentMapper appointmentMapper;
    private final CheckinMapper checkinMapper;
    private final PackageMapper packageMapper;
    private final ReportMapper reportMapper;
    private final ExamRecordMapper examRecordMapper;

    /** 报告号最长 32 位(varchar(32)) */
    private static final int MAX_REPORT_NO = 32;

    /**
     * 生成结果。
     * <p>
     * 不再带 itemCount / abnormalCount:报告不再生成检查项,项数/异常数没有业务含义,
     * 管理端只需要 reportNo 去「报告上传」页传 PDF。
     */
    public record GenerateResult(Long reportId, String reportNo, boolean alreadyExisted) {
    }

    /**
     * 生成报告。
     *
     * @param appointmentId 预约 id
     * @param operId        操作人(管理端账号 id),写进体检记录的 audit_by
     */
    @Transactional(rollbackFor = Exception.class)
    public GenerateResult generate(Long appointmentId, Long operId) {
        AppointmentEntity appt = appointmentMapper.selectById(appointmentId);
        if (appt == null) {
            throw new BizException("预约不存在");
        }

        // 幂等:已经出过报告,直接把原来的还回去
        ReportEntity existed = findReport(appointmentId);
        if (existed != null) {
            log.info("[报告] 已存在,跳过生成 apptNo={} reportNo={}", appt.getApptNo(), existed.getReportNo());
            return new GenerateResult(existed.getId(), existed.getReportNo(), true);
        }

        // 没签到不能出报告:体检根本没做,不能凭空造报告
        CheckinEntity checkin = checkinMapper.selectOne(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getAppointmentId, appointmentId)
                .last("limit 1"));
        if (checkin == null) {
            throw new BizException("该预约还没有签到,无法生成报告");
        }
        if (appt.getStatus() != null && appt.getStatus() == 2) {
            throw new BizException("预约已取消,无法生成报告");
        }

        // 套餐必须配置了检查项目:没配检查项的套餐等于没做体检,不能出报告。
        // 这里只做"有没有配置"的校验,不再拿它生成任何结果值。
        List<PackageItemVo> items = packageMapper.selectItemsByPackageId(appt.getPackageId());
        if (items == null || items.isEmpty()) {
            throw new BizException("该套餐未配置检查项目,无法生成报告");
        }

        LocalDateTime now = LocalDateTime.now();

        // ① 体检记录:报告必须挂在体检记录上(exam_record_id NOT NULL)
        ExamRecordEntity exam = findExamRecord(appointmentId);
        if (exam == null) {
            exam = new ExamRecordEntity();
            exam.setAppointmentId(appointmentId);
            exam.setMemberName(appt.getMemberName());
            exam.setMemberIdCardMask(appt.getMemberIdCardMask());
            exam.setStatus(3);           // 已审核:演示环境生成即终态
            exam.setAbnormalCount(0);    // 不再统计检查项,异常数恒为 0(列保留,不动表结构)
            exam.setSubmitTime(now);
            exam.setAuditTime(now);
            exam.setAuditBy(operId);
            examRecordMapper.insert(exam);
        }

        // ② 报告
        ReportEntity report = new ReportEntity();
        report.setReportNo(reportNo(appt));
        report.setExamRecordId(exam.getId());
        report.setCustomerId(appt.getCustomerId());
        report.setAppointmentId(appt.getId());
        report.setStatus(0);             // 0 = 待上传:报告记录先建好,管理端上传 PDF 后才置 2 已上传
        report.setGeneratedTime(now);
        report.setRetryCount(0);
        try {
            reportMapper.insert(report);
        } catch (DuplicateKeyException e) {
            // 并发:另一次请求已经生成了,回查后返回
            ReportEntity concurrent = findReport(appointmentId);
            if (concurrent != null) {
                log.info("[报告] 并发生成,返回已有报告 apptNo={} reportNo={}",
                        appt.getApptNo(), concurrent.getReportNo());
                return new GenerateResult(concurrent.getId(), concurrent.getReportNo(), true);
            }
            throw e;
        }

        // ③ 回写体检记录 / 预约 / 排队状态(不再写 app_report_item)
        ExamRecordEntity examUpdate = new ExamRecordEntity();
        examUpdate.setId(exam.getId());
        examUpdate.setStatus(3);
        examUpdate.setAuditTime(now);
        examUpdate.setAuditBy(operId);
        examRecordMapper.updateById(examUpdate);

        AppointmentEntity apptUpdate = new AppointmentEntity();
        apptUpdate.setId(appt.getId());
        apptUpdate.setStatus(1);         // 1 = 已完成
        appointmentMapper.updateById(apptUpdate);

        CheckinEntity checkinUpdate = new CheckinEntity();
        checkinUpdate.setId(checkin.getId());
        checkinUpdate.setQueueStatus(3); // 3 = 已完成
        checkinMapper.updateById(checkinUpdate);

        // 报告内容以管理端上传的 PDF 为准,这里只记报告号
        log.info("[报告] 生成成功 apptNo={} reportNo={} 待上传 PDF",
                appt.getApptNo(), report.getReportNo());
        return new GenerateResult(report.getId(), report.getReportNo(), false);
    }

    /** 报告号:AP20261202001 → RPT20261202001,与预约单号一一对应,天然唯一 */
    private static String reportNo(AppointmentEntity appt) {
        String apptNo = appt.getApptNo() == null ? "" : appt.getApptNo();
        String no = apptNo.startsWith("AP") ? "RPT" + apptNo.substring(2) : "RPT" + apptNo;
        if (no.length() > MAX_REPORT_NO) {
            no = no.substring(0, MAX_REPORT_NO);
        }
        return no;
    }

    private ReportEntity findReport(Long appointmentId) {
        return reportMapper.selectOne(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getAppointmentId, appointmentId)
                .last("limit 1"));
    }

    private ExamRecordEntity findExamRecord(Long appointmentId) {
        return examRecordMapper.selectOne(new LambdaQueryWrapper<ExamRecordEntity>()
                .eq(ExamRecordEntity::getAppointmentId, appointmentId)
                .last("limit 1"));
    }
}
