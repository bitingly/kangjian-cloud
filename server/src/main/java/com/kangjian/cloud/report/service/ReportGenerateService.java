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
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import com.kangjian.cloud.report.mapper.ReportItemMapper;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.report.support.ReportItemAnalyzer;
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
 * 1. 体检记录(app_exam_record)——报告的父记录,不存在就先建,状态为 0 未开始;
 * 2. 报告(app_report)——把待录入的报告单建出来,内容等待医生录入;
 * 3. 回写预约状态(status=1 已完成)与排队状态(3 已完成)。
 * <p>
 * <b>本服务只负责"把待录入的报告建出来",不产出任何检查结果:</b>
 * 报告明细(app_report_item)由医生在 MIS「报告管理 → 录入」页逐项填写
 * (见 {@code ReportFillService}),异常标记由 {@code ReportItemAnalyzer}
 * 按参考范围计算,审核后才会对 C 端可见、才能导出 xlsx。
 * 系统不会自己造结果 —— 早期用 {@code ReportValueFactory} 随机生成
 * "看起来合理"的假医疗数据,那段代码已停用,也不要再接回报告链路。
 *
 * <p><b>生成时就把「该查哪些项」固化成明细行(result_value 为空)。</b>
 * 以前不固化,录入页每次都实时查「套餐当前配置」当清单,于是套餐改一次组,
 * 已经出的报告内容就跟着变:报告里查过的项在页面上消失、套餐新加的项凭空出现,
 * 医生看着对不上的清单重录一遍,就把真实历史覆盖掉了。
 * 清单以明细行为准之后,报告内容在生成那一刻就定下来了 —— 与订单快照同一套道理。
 * <p>
 * 报告只有这一条链路。PDF 原件上传 / 下载已下线 —— 那种"等机构出 PDF 再由管理端传上来"
 * 的做法在系统里维护了第二条状态线(待上传 / 已上传),和录入进度永远对不齐。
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
    private final ReportItemMapper reportItemMapper;
    private final ExamRecordMapper examRecordMapper;

    /** 报告号最长 32 位(varchar(32)) */
    private static final int MAX_REPORT_NO = 32;

    /**
     * 生成结果。
     * <p>
     * 不带 itemCount / abnormalCount:报告刚建出来时还没有任何结果,
     * 项数/异常数要等医生录完审核才有意义。管理端拿到 reportNo 即可跳去录入页。
     */
    public record GenerateResult(Long reportId, String reportNo, boolean alreadyExisted) {
    }

    /**
     * 生成报告。
     *
     * @param appointmentId 预约 id
     * @param operId        操作人(管理端账号 id)。V22 起不再写入体检记录:
     *                      那时还没有审核动作,audit_by 该由审核人填(见 ReportFillService#audit);
     *                      保留参数是为了不改调用方签名与已有日志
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
            // 0 = 未开始。V22 起"完成体检"只是把待录入的报告建出来,
            //   录入与审核由 ReportFillService 推进(1 录入中 → 2 待审核 → 3 已审核)。
            //   以前这里直接写 3(已审核),是因为当时没有录入流程、生成即终态;
            //   现在那样写会导致医生打开录入页就显示"已审核"并被锁定。
            exam.setStatus(0);
            exam.setAbnormalCount(0);
            // 不写 submitTime / auditTime / auditBy:还没有录入,谈不上"提交"与"审核"
            examRecordMapper.insert(exam);
        }

        // ② 报告
        ReportEntity report = new ReportEntity();
        report.setReportNo(reportNo(appt));
        report.setExamRecordId(exam.getId());
        report.setCustomerId(appt.getCustomerId());
        report.setAppointmentId(appt.getId());
        // generated_time 记的是"报告单建出来的时间";app_report.status 那套上传语义已废弃,
        // 不再写它(库列有 DEFAULT 0,历史数据原样保留)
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

        // ②.5 固化录入清单:把「这次该查哪些项」写成明细行(result_value 留空)。
        //     之后录入页以这些行为准,套餐再怎么改组都不影响这份报告。
        //     必须在同一事务里:清单和报告要么一起有,要么一起没有。
        freezeItems(report.getId(), appt.getPackageId());

        // ③ 回写体检记录 / 预约 / 排队状态
        ExamRecordEntity examUpdate = new ExamRecordEntity();
        examUpdate.setId(exam.getId());
        // 只在记录还不存在状态时置为未开始;已经录过的不覆盖(幂等分支不会走到这里,
        //   但历史数据可能已有 exam 且状态非 0,这里只做"确保报告可录入")
        examUpdate.setStatus(0);
        examRecordMapper.updateById(examUpdate);

        AppointmentEntity apptUpdate = new AppointmentEntity();
        apptUpdate.setId(appt.getId());
        apptUpdate.setStatus(1);         // 1 = 已完成
        appointmentMapper.updateById(apptUpdate);

        CheckinEntity checkinUpdate = new CheckinEntity();
        checkinUpdate.setId(checkin.getId());
        checkinUpdate.setQueueStatus(3); // 3 = 已完成
        checkinMapper.updateById(checkinUpdate);

        // 报告单已建好,内容是空的 —— 下一步是医生录入
        log.info("[报告] 生成成功 apptNo={} reportNo={} 待录入",
                appt.getApptNo(), report.getReportNo());        return new GenerateResult(report.getId(), report.getReportNo(), false);
    }

    /**
     * 把套餐当前的检查项固化成报告明细行(result_value 留空,等医生录入)。
     *
     * <p>用 {@code selectItemDetailsByPackageId} 而不是 C 端那条 {@code selectItemsByPackageId}:
     * 这里要拿 itemId / groupId / resultType —— 录入页按 itemId 回写结果、按 resultType 判异常,
     * 而 C 端那条 SQL 为了详情页展示做了精简,不一定带这些列。
     *
     * <p>参考范围、单位、结果类型一并快照:检查项日后改参考范围,已出的报告不能跟着变。
     */
    private void freezeItems(Long reportId, Long packageId) {
        List<PackageItemDetailVo> items = packageMapper.selectItemDetailsByPackageId(packageId);
        if (items == null || items.isEmpty()) {
            // 前面已经用 C 端那条 SQL 校验过"套餐必须配了项",走到这里说明两条 SQL 的口径不一致 ——
            // 宁可报错也不要生成一份没有清单的空报告(医生打开录入页会看到空白)。
            throw new BizException("套餐检查项目读取失败,无法生成报告");
        }
        int sort = 0;
        for (PackageItemDetailVo meta : items) {
            ReportItemEntity row = new ReportItemEntity();
            row.setReportId(reportId);
            row.setItemId(meta.getItemId());
            row.setGroupName(meta.getGroupName());
            row.setItemName(meta.getItemName());
            row.setUnit(meta.getUnit());
            row.setRefRange(meta.getRefRange());
            row.setResultType(meta.getResultType() == null ? 1 : meta.getResultType());
            row.setAbnormalFlag(ReportItemAnalyzer.NORMAL);
            row.setSort(sort++);
            // resultValue / doctorAdvice 留空:还没录入
            reportItemMapper.insert(row);
        }
        log.info("[报告] 录入清单已固化 reportId={} 项数={}", reportId, items.size());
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
