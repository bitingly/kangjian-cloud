package com.kangjian.cloud.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import com.kangjian.cloud.report.vo.ReportFillGroupVO;
import com.kangjian.cloud.report.vo.ReportFillItemVO;
import com.kangjian.cloud.report.vo.ReportFillVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 体检结果录入:把"这个套餐该查哪些项"变成一张医生可以逐项填写的表格。
 *
 * <p><b>这是报告链路上真正有业务含量的一段,也是本项目刻意保留的"真逻辑":</b>
 * <ul>
 *   <li>清单以<b>套餐当前配置</b>为准 —— 医生看到的是这个套餐该查的全部项目,
 *       不是库里已有的几行;</li>
 *   <li>参考范围、单位、结果类型都从 <b>pms_item 取快照</b>,写进 app_report_item ——
 *       前端传过来的只有"哪个项目、填了什么值",篡改不了参考范围;</li>
 *   <li>异常标记由 {@link ReportItemAnalyzer} 按参考范围算,前端传了也不认;</li>
 *   <li>提交是<b>全量覆盖</b>:同一事务里先删后插,网络重试不会产生重复项;</li>
 *   <li>审核后锁定,已出的报告不能再改(要改只能重新生成,历史留档)。</li>
 * </ul>
 *
 * <p><b>状态只有一个来源:</b> 录入进度写在 app_exam_record.status
 * (未开始/录入中/待审核/已审核)。app_report.status 那套"待上传/已上传"的文件语义
 * 随 PDF 功能下线已废弃,代码不再读写。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportFillService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** result_value 是 varchar(255) */
    private static final int MAX_RESULT = 255;
    /** doctor_advice 是 varchar(500) */
    private static final int MAX_ADVICE = 500;

    private static final int EXAM_NOT_STARTED = 0;
    private static final int EXAM_FILLING = 1;
    private static final int EXAM_PENDING_AUDIT = 2;
    private static final int EXAM_AUDITED = 3;

    private final ReportMapper reportMapper;
    private final ReportItemMapper reportItemMapper;
    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    private final ExamRecordMapper examRecordMapper;

    /* ==================== 读取:录入清单 ==================== */

    /**
     * 录入清单:套餐该查的项 + 已填结果合并。
     * <p>只读,不发号也不改状态 —— 医生打开页面看一眼不该产生任何副作用。
     */
    @Transactional(readOnly = true)
    public ReportFillVO fillList(Long reportId) {
        Context ctx = load(reportId);
        return build(ctx);
    }

    /* ==================== 写入:保存录入 ==================== */

    /**
     * 保存录入结果。
     *
     * <p>按【已固化的明细行】逐行更新,不再删了重插。
     * 删了重插会把没填的项也一起删掉,下次打开页面清单就少了几项 ——
     * 清单必须始终等于报告生成时固化下来的那一批。
     *
     * @return 保存后的清单(前端直接用它刷新,不用再发一次查询)
     */
    @Transactional(rollbackFor = Exception.class)
    public ReportFillVO save(Long reportId, ReportFillDTO dto) {
        Context ctx = load(reportId);
        if (ctx.exam != null && Integer.valueOf(EXAM_AUDITED).equals(ctx.exam.getStatus())) {
            throw new BizException("报告已审核,不能再修改;如确需更正,请重新生成一份报告");
        }
        if (ctx.existing.isEmpty()) {
            throw new BizException("该报告没有检查项目清单,无法录入");
        }

        // 只能写本报告清单里的行:rowId 天然限定在本报告内,
        // 前端伪造不出别的报告的行 —— 也不会凭空多出一项(导出时还带着别人的参考范围)。
        Map<Long, ReportItemEntity> byRowId = ctx.existing.stream()
                .filter(r -> r.getId() != null)
                .collect(Collectors.toMap(ReportItemEntity::getId, Function.identity(), (a, b) -> a));

        Set<Long> seen = new LinkedHashSet<>();
        int abnormal = 0;
        int filled = 0;

        List<ReportFillDTO.ItemResult> submitted = dto.getItems() == null ? List.of() : dto.getItems();
        for (ReportFillDTO.ItemResult result : submitted) {
            if (result == null || result.getRowId() == null) {
                continue;
            }
            ReportItemEntity row = byRowId.get(result.getRowId());
            if (row == null) {
                throw new BizException("检查项不属于该报告: " + result.getRowId());
            }
            if (!seen.add(row.getId())) {
                throw new BizException("同一检查项重复提交: " + row.getItemName());
            }

            String value = trimTo(result.getResultValue(), MAX_RESULT);
            String advice = trimTo(result.getDoctorAdvice(), MAX_ADVICE);
            // 异常标记由后端按【快照的参考范围】算,前端传了也不认
            int flag = ReportItemAnalyzer.judge(value, row.getRefRange(), row.getResultType());
            if (StringUtils.hasText(value)) {
                filled++;
            }
            if (flag != ReportItemAnalyzer.NORMAL) {
                abnormal++;
            }

            ReportItemEntity update = new ReportItemEntity();
            update.setId(row.getId());
            update.setResultValue(value);
            update.setDoctorAdvice(advice);
            update.setAbnormalFlag(flag);
            reportItemMapper.updateById(update);
        }

        // 录入进度:一项没填=未开始,填满=待审核,其余=录入中
        int status = filled == 0 ? EXAM_NOT_STARTED
                : (filled >= ctx.existing.size() ? EXAM_PENDING_AUDIT : EXAM_FILLING);
        updateExam(ctx, status, abnormal, false, null);

        log.info("[报告录入] 保存 reportNo={} 清单项数={} 本次提交={} 已填={} 异常={} 状态={}",
                ctx.report.getReportNo(), ctx.existing.size(), submitted.size(), filled, abnormal, status);

        return build(load(reportId));
    }

    /* ==================== 写入:审核 ==================== */

    /**
     * 审核:写结论与建议,体检记录置为已审核。
     *
     * <p>审核至少要有一项结果 —— 一份全是空白的报告没有审核的意义。
     * 允许漏项(弃检是真实场景),未填项在导出时空着。
     */
    @Transactional(rollbackFor = Exception.class)
    public ReportFillVO audit(Long reportId, ReportAuditDTO dto, Long operId) {
        Context ctx = load(reportId);
        if (ctx.exam == null) {
            throw new BizException("报告没有对应的体检记录,无法审核");
        }
        if (Integer.valueOf(EXAM_AUDITED).equals(ctx.exam.getStatus())) {
            throw new BizException("该报告已审核,请勿重复提交");
        }

        List<ReportItemEntity> filled = ctx.existing.stream()
                .filter(i -> StringUtils.hasText(i.getResultValue()))
                .toList();
        if (filled.isEmpty()) {
            throw new BizException("还没有录入任何检查结果,不能审核出报告");
        }

        ReportEntity update = new ReportEntity();
        update.setId(reportId);
        update.setConclusion(trimTo(dto.getConclusion(), 1000));
        update.setAdvice(trimTo(dto.getAdvice(), 1000));
        update.setExamDoctor(trimTo(dto.getExamDoctor(), 50));
        reportMapper.updateById(update);

        int abnormal = (int) filled.stream()
                .filter(i -> i.getAbnormalFlag() != null && i.getAbnormalFlag() != ReportItemAnalyzer.NORMAL)
                .count();
        updateExam(ctx, EXAM_AUDITED, abnormal, true, operId);

        log.info("[报告审核] reportNo={} 已填={}/{} 异常={} 审核人={}",
                ctx.report.getReportNo(), filled.size(), ctx.existing.size(), abnormal, operId);

        return build(load(reportId));
    }

    /* ==================== 内部 ==================== */

    /** 一次读取里用到的全部上下文,避免每个方法重复查同一批表 */
    private record Context(ReportEntity report, AppointmentEntity appointment,
                           ExamRecordEntity exam, List<ReportItemEntity> existing,
                           String packageName, String storeName) {
    }

    private Context load(Long reportId) {
        if (reportId == null) {
            throw new BizException("报告 ID 不能为空");
        }
        ReportEntity report = reportMapper.selectById(reportId);
        if (report == null) {
            throw new BizException("报告不存在");
        }
        AppointmentEntity appointment = appointmentMapper.selectById(report.getAppointmentId());
        if (appointment == null) {
            throw new BizException("报告对应的预约不存在");
        }
        ExamRecordEntity exam = report.getExamRecordId() == null
                ? null : examRecordMapper.selectById(report.getExamRecordId());

        // 录入清单 = 【报告自己的明细行】,不是套餐当前配置。
        //   明细行在报告生成时就固化好了(见 ReportGenerateService#freezeItems),
        //   套餐之后再怎么改组,这份报告该查哪些项都不会变。
        //   旧实现实时查套餐,套餐改一次组,已出报告的内容就跟着漂移 ——
        //   报告里查过的项在页面上消失、套餐新加的项凭空出现,医生重录就把历史覆盖了。
        List<ReportItemEntity> existing = reportItemMapper.selectList(
                new LambdaQueryWrapper<ReportItemEntity>()
                        .eq(ReportItemEntity::getReportId, reportId)
                        .orderByAsc(ReportItemEntity::getSort)
                        .orderByAsc(ReportItemEntity::getId));

        PackageEntity pkg = packageMapper.selectById(appointment.getPackageId());
        StoreEntity store = appointment.getStoreId() == null
                ? null : storeMapper.selectById(appointment.getStoreId());

        return new Context(report, appointment, exam, existing,
                pkg == null ? null : pkg.getName(),
                store == null ? null : store.getName());
    }

    private ReportFillVO build(Context ctx) {
        // 清单就是明细行本身,按组聚合即可。
        // 不再需要"套餐当前项 vs 已存结果"的两套数据合并 —— 那正是内容漂移的来源。
        Map<String, ReportFillGroupVO.ReportFillGroupVOBuilder> groupBuilders = new LinkedHashMap<>();
        Map<String, List<ReportFillItemVO>> groupItems = new LinkedHashMap<>();
        Map<String, int[]> counters = new LinkedHashMap<>();   // [total, filled]

        int filled = 0;
        int abnormal = 0;

        for (ReportItemEntity row : ctx.existing) {
            String value = row.getResultValue();
            int flag = row.getAbnormalFlag() == null ? ReportItemAnalyzer.NORMAL : row.getAbnormalFlag();
            boolean hasValue = StringUtils.hasText(value);
            if (hasValue) {
                filled++;
            }
            if (flag != ReportItemAnalyzer.NORMAL) {
                abnormal++;
            }

            ReportFillItemVO vo = ReportFillItemVO.builder()
                    .rowId(row.getId())
                    .itemId(row.getItemId())
                    .itemName(row.getItemName())
                    .unit(row.getUnit())
                    .refRange(row.getRefRange())
                    .resultType(row.getResultType())
                    .resultValue(value)
                    .abnormalFlag(flag)
                    .abnormalText(ReportItemAnalyzer.flagText(flag))
                    .doctorAdvice(row.getDoctorAdvice())
                    .build();

            // 按组名聚合(明细行里存的是组名快照,没有 groupId:历史数据也没有)
            String groupKey = StringUtils.hasText(row.getGroupName()) ? row.getGroupName() : "其他";
            groupItems.computeIfAbsent(groupKey, k -> new ArrayList<>()).add(vo);
            int[] c = counters.computeIfAbsent(groupKey, k -> new int[]{0, 0});
            c[0]++;
            if (hasValue) {
                c[1]++;
            }
            groupBuilders.computeIfAbsent(groupKey, k -> ReportFillGroupVO.builder()
                    .groupName(groupKey));
        }

        List<ReportFillGroupVO> groups = new ArrayList<>(groupBuilders.size());
        for (Map.Entry<String, ReportFillGroupVO.ReportFillGroupVOBuilder> e : groupBuilders.entrySet()) {
            int[] c = counters.get(e.getKey());
            groups.add(e.getValue()
                    .items(groupItems.get(e.getKey()))
                    .itemCount(c[0])
                    .filledCount(c[1])
                    .build());
        }

        Integer examStatus = ctx.exam == null ? EXAM_NOT_STARTED : ctx.exam.getStatus();
        return ReportFillVO.builder()
                .id(ctx.report.getId())
                .reportNo(ctx.report.getReportNo())
                .memberName(ctx.appointment.getMemberName())
                .idCardMask(ctx.appointment.getMemberIdCardMask())
                .packageName(ctx.packageName)
                .storeName(ctx.storeName)
                .examDate(ctx.appointment.getExamDate() == null
                        ? null : ctx.appointment.getExamDate().format(DATE_FMT))
                .apptNo(ctx.appointment.getApptNo())
                .examStatus(examStatus)
                .examStatusText(examStatusText(examStatus))
                .filledCount(filled)
                .totalCount(ctx.existing.size())
                .abnormalCount(abnormal)
                .conclusion(ctx.report.getConclusion())
                .advice(ctx.report.getAdvice())
                .examDoctor(ctx.report.getExamDoctor())
                .audited(Integer.valueOf(EXAM_AUDITED).equals(examStatus))
                .groups(groups)
                .build();
    }

    /** 体检记录状态与异常数回写;没有体检记录时补建一条(历史报告可能缺失) */
    private void updateExam(Context ctx, int status, int abnormal, boolean audit, Long operId) {
        LocalDateTime now = LocalDateTime.now();
        if (ctx.exam == null) {
            ExamRecordEntity exam = new ExamRecordEntity();
            exam.setAppointmentId(ctx.appointment.getId());
            exam.setMemberName(ctx.appointment.getMemberName());
            exam.setMemberIdCardMask(ctx.appointment.getMemberIdCardMask());
            exam.setStatus(status);
            exam.setAbnormalCount(abnormal);
            exam.setSubmitTime(now);
            if (audit) {
                exam.setAuditTime(now);
                exam.setAuditBy(operId);
            }
            examRecordMapper.insert(exam);
            return;
        }

        ExamRecordEntity update = new ExamRecordEntity();
        update.setId(ctx.exam.getId());
        // 带上读到的版本号 → 乐观锁插件拼成 WHERE id=? AND version=?。
        // 两个人同时录同一份报告:后提交的那个版本已过期,影响 0 行,下面抛异常让整个事务回滚
        //   —— 它会连自己刚 delete/insert 掉的明细一起撤销,先提交那位录的东西原样还在。
        //   这是「全量覆盖」唯一能接受的失败方式:宁可报错让人重来,也不能静默吞掉别人的录入。
        update.setVersion(ctx.exam.getVersion());
        update.setStatus(status);
        update.setAbnormalCount(abnormal);
        update.setSubmitTime(now);
        if (audit) {
            update.setAuditTime(now);
            update.setAuditBy(operId);
        }
        if (examRecordMapper.updateById(update) == 0) {
            throw new BizException("报告已被他人修改,请刷新后重新录入");
        }
    }

    private static String examStatusText(Integer status) {
        if (status == null) {
            return "未开始";
        }
        return switch (status) {
            case EXAM_FILLING -> "录入中";
            case EXAM_PENDING_AUDIT -> "待审核";
            case EXAM_AUDITED -> "已审核";
            default -> "未开始";
        };
    }

    private static String trimTo(String s, int max) {
        if (!StringUtils.hasText(s)) {
            return null;
        }
        String v = s.trim();
        return v.length() <= max ? v : v.substring(0, max);
    }
}
