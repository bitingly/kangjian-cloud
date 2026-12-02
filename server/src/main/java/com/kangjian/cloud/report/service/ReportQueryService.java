package com.kangjian.cloud.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.entity.ReportItemEntity;
import com.kangjian.cloud.report.mapper.ReportItemMapper;
import com.kangjian.cloud.report.mapper.ReportMapper;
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
import java.util.stream.Collectors;

/** 我的体检报告。所有查询都带 customer_id,防越权。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportQueryService {

    private final ReportMapper reportMapper;
    private final ReportItemMapper reportItemMapper;
    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;

    /** 状态码 → 文字(前端用 "已生成" 判断是否可下载) */
    static String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case 0 -> "待生成";
            case 1 -> "生成中";
            case 2 -> "已生成";
            case 3 -> "生成失败";
            default -> "未知";
        };
    }

    /**
     * 下载文件名:报告号 + .txt
     *
     * ★ P1-9:以前这里是 reportNo + ".pdf",而 ReportController.download 实际发的是
     *   text/plain + ".txt",前端按钮又写"下载 docx" —— 三处说法互相打架。
     *   现在统一成【UTF-8 纯文本(.txt)的演示版导出】:
     *     · 报告列表 / 详情展示的 fileName  = xxx.txt
     *     · 后端实际下载的 Content-Type     = text/plain;charset=UTF-8
     *     · 前端按钮文案                    = "下载报告(.txt)"
     *   要升级成 PDF 时,改这一个方法和 ReportController.download 两处,再同步前端文案即可。
     */
    public static String fileName(ReportEntity r) {
        return (r.getReportNo() == null ? "report" : r.getReportNo()) + ".txt";
    }

    public List<ReportVO> list() {
        Long customerId = UserContext.getUserId();

        List<ReportEntity> reports = reportMapper.selectList(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getCustomerId, customerId)
                .orderByDesc(ReportEntity::getId));
        if (reports.isEmpty()) {
            return Collections.emptyList();
        }

        // 批量查 预约(取体检日期/体检人/套餐) 和 套餐名,避免 N+1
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

        return reports.stream()
                .map(r -> toVO(r, apptMap.get(r.getAppointmentId()), pkgNames))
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

        List<ReportItemVO> items = reportItemMapper.selectList(new LambdaQueryWrapper<ReportItemEntity>()
                        .eq(ReportItemEntity::getReportId, r.getId())
                        .orderByAsc(ReportItemEntity::getSort)
                        .orderByAsc(ReportItemEntity::getId))
                .stream().map(ReportQueryService::toItemVO).toList();

        return ReportDetailVO.builder()
                .id(r.getId())
                .reportNo(r.getReportNo())
                .packageName(packageName)
                .customerName(appt == null ? null : appt.getMemberName())
                .examDate(appt == null || appt.getExamDate() == null ? null : appt.getExamDate().toString())
                .status(statusText(r.getStatus()))
                .statusCode(r.getStatus())
                .fileName(fileName(r))
                .generatedTime(r.getGeneratedTime() == null ? null : r.getGeneratedTime().toString())
                .items(items)
                .build();
    }

    /** 下载用:校验归属后返回报告实体 */
    public ReportEntity getOwnedReport(Long id) {
        Long customerId = UserContext.getUserId();
        ReportEntity r = reportMapper.selectOne(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getId, id)
                .eq(ReportEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (r == null) {
            throw new BizException("报告不存在");
        }
        if (!Integer.valueOf(2).equals(r.getStatus())) {
            throw new BizException("报告尚未生成完成,暂时无法下载");
        }
        return r;
    }

    private static ReportVO toVO(ReportEntity r, AppointmentEntity appt, Map<Long, String> pkgNames) {
        return ReportVO.builder()
                .id(r.getId())
                .reportNo(r.getReportNo())
                .packageName(appt == null ? null : pkgNames.get(appt.getPackageId()))
                .customerName(appt == null ? null : appt.getMemberName())
                .examDate(appt == null ? null : appt.getExamDate())
                .status(statusText(r.getStatus()))
                .statusCode(r.getStatus())
                .fileName(fileName(r))
                .generatedTime(r.getGeneratedTime() == null ? null : r.getGeneratedTime().toString())
                .build();
    }

    private static ReportItemVO toItemVO(ReportItemEntity i) {
        boolean abnormal = i.getAbnormalFlag() != null && i.getAbnormalFlag() != 0;
        String result = i.getResultValue() == null ? "" : i.getResultValue();
        if (i.getUnit() != null && !i.getUnit().isBlank()) {
            result = result + " " + i.getUnit();
        }
        if (i.getRefRange() != null && !i.getRefRange().isBlank()) {
            result = result + "(参考 " + i.getRefRange() + ")";
        }
        return ReportItemVO.builder()
                .groupName(i.getGroupName())
                .name(i.getItemName())
                .result(result)
                .abnormal(abnormal)
                .suggestion(i.getDoctorAdvice())
                .build();
    }
}