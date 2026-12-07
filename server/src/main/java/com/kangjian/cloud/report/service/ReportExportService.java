package com.kangjian.cloud.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import com.kangjian.cloud.report.mapper.ReportItemMapper;
import com.kangjian.cloud.report.support.ReportExcelExporter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;

/**
 * 报告导出:把库里结构化好的结果交给 {@link ReportExcelExporter} 生成 xlsx。
 *
 * <p><b>只导出已审核的报告:</b> 录入到一半的报告导出去,等于把半成品发给客户 ——
 * 缺项、没结论、没签字。所以这里以 app_exam_record.status == 3(已审核)为唯一放行条件。
 * 报告没有第二套状态:PDF 上传那套"待上传 / 已上传"已随功能下线废弃,
 * app_report.status 列保留但代码不再读写。
 *
 * <p><b>归属校验不在这里:</b> 管理端按权限点放行,C 端由调用方先过
 * {@code ReportQueryService#getOwnedReport}(带 customer_id)再把实体传进来。
 * 这样"谁能看"由入口决定,"导什么"由这里决定,两件事不混在一起。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportExportService {

    /** 导出结果:文件名 + 内容。controller 只负责写响应头 */
    public record ExportFile(String fileName, byte[] content) {
    }

    private static final int EXAM_AUDITED = 3;

    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final ReportItemMapper reportItemMapper;
    private final ExamRecordMapper examRecordMapper;
    private final ReportExcelExporter exporter;

    /**
     * 生成 xlsx。
     *
     * @param report 已经过归属/权限校验的报告
     */
    public ExportFile export(ReportEntity report) {
        if (report == null) {
            throw new BizException("报告不存在");
        }

        ExamRecordEntity exam = report.getExamRecordId() == null ? null
                : examRecordMapper.selectById(report.getExamRecordId());
        if (exam == null || !Integer.valueOf(EXAM_AUDITED).equals(exam.getStatus())) {
            throw new BizException("报告尚未完成录入与审核,暂不能导出");
        }

        AppointmentEntity appointment = report.getAppointmentId() == null ? null
                : appointmentMapper.selectById(report.getAppointmentId());

        List<ReportItemEntity> items = reportItemMapper.selectList(
                new LambdaQueryWrapper<ReportItemEntity>()
                        .eq(ReportItemEntity::getReportId, report.getId())
                        .orderByAsc(ReportItemEntity::getSort));
        if (items.isEmpty()) {
            throw new BizException("报告没有任何检查结果,无法导出");
        }

        String packageName = null;
        String storeName = null;
        if (appointment != null) {
            if (appointment.getPackageId() != null) {
                PackageEntity pkg = packageMapper.selectById(appointment.getPackageId());
                packageName = pkg == null ? null : pkg.getName();
            }
            if (appointment.getStoreId() != null) {
                StoreEntity store = storeMapper.selectById(appointment.getStoreId());
                storeName = store == null ? null : store.getName();
            }
        }

        try {
            byte[] content = exporter.toXlsx(report, appointment, packageName, storeName, items);
            String fileName = exporter.recommendedFileName(report, appointment);
            log.info("[报告导出] reportNo={} 项数={} 大小={}B", report.getReportNo(), items.size(), content.length);
            return new ExportFile(fileName, content);
        } catch (IOException e) {
            // 导出失败是服务端问题,不是用户输入错误:给 500 而不是 400
            log.error("[报告导出] 生成 xlsx 失败 reportNo={} err={}", report.getReportNo(), e.getMessage(), e);
            throw new BizException(500, "报告导出失败,请稍后重试");
        }
    }
}
