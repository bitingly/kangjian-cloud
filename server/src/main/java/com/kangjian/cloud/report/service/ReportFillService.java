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
     * 全量保存录入结果。
     *
     * @return 保存后的清单(前端直接用它刷新,不用再发一次查询)
     */
    @Transactional(rollbackFor = Exception.class)
    public ReportFillVO save(Long reportId, ReportFillDTO dto) {
        Context ctx = load(reportId);
        if (ctx.exam != null && Integer.valueOf(EXAM_AUDITED).equals(ctx.exam.getStatus())) {
            throw new BizException("报告已审核,不能再修改;如确需更正,请重新生成一份报告");
        }
        if (ctx.items.isEmpty()) {
            throw new BizException("该套餐未配置检查项目,无法录入");
        }

        // 只有本套餐内的项目可以写入:否则前端塞一个别的套餐的 itemId 进来,
        // 报告里就会凭空多出一项(导出时还带着别人的参考范围)
        Map<Long, PackageItemDetailVo> allowed = ctx.items.stream()
                .collect(Collectors.toMap(PackageItemDetailVo::getItemId, Function.identity(), (a, b) -> a));

        List<ReportItemEntity> rows = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        int abnormal = 0;
        int filled = 0;
        int sort = 0;

        List<ReportFillDTO.ItemResult> submitted = dto.getItems() == null ? List.of() : dto.getItems();
        for (ReportFillDTO.ItemResult result : submitted) {
            if (result == null || result.getItemId() == null) {
                continue;
            }
            PackageItemDetailVo meta = allowed.get(result.getItemId());
            if (meta == null) {
                throw new BizException("检查项不属于该套餐: " + result.getItemId());
            }
            if (!seen.add(result.getItemId())) {
                throw new BizException("同一检查项重复提交: " + meta.getItemName());
            }

            String value = trimTo(result.getResultValue(), MAX_RESULT);
            String advice = trimTo(result.getDoctorAdvice(), MAX_ADVICE);
            // 结果和建议都空 → 这一项还没做,不落库。
            // 好处:app_report_item 里只有真实结果,导出报告不会出现一屏空行;
            //   下次打开页面时未填项由"套餐清单"补出来,信息不会丢。
            if (!StringUtils.hasText(value) && !StringUtils.hasText(advice)) {
                continue;
            }

            int flag = ReportItemAnalyzer.judge(value, meta.getRefRange(), meta.getResultType());
            if (StringUtils.hasText(value)) {
                filled++;
            }
            if (flag != ReportItemAnalyzer.NORMAL) {
                abnormal++;
            }

            ReportItemEntity row = new ReportItemEntity();
            row.setReportId(reportId);
            row.setItemId(meta.getItemId());
            row.setGroupName(meta.getGroupName());
            row.setItemName(meta.getItemName());
            row.setUnit(meta.getUnit());
            row.setRefRange(meta.getRefRange());
            row.setResultType(meta.getResultType());
            row.setResultValue(value);
            row.setAbnormalFlag(flag);
            row.setDoctorAdvice(advice);
            row.setSort(sort++);
            rows.add(row);
        }

        // 全量覆盖:先删后插。
        // 这里没有加锁,并发安全靠的是【后面 updateExam 的乐观锁】:
        //   两个请求都走到这里时,后提交的那个会因为 version 过期而整单回滚。
        // 不要把 uk_report_item(report_id, item_id) 当成并发保护——
        //   它只在"表里原本没有行"(两边都 INSERT 同一个 item_id)时才会报错;
        //   已有数据再录时,后到的是先 DELETE 掉前一位刚插的行再插自己的,唯一键根本管不着。 
        reportItemMapper.delete(new LambdaQueryWrapper<ReportItemEntity>()
                .eq(ReportItemEntity::getReportId, reportId));
        for (ReportItemEntity row : rows) {
            reportItemMapper.insert(row);
        }

        // 录入进度:一项没填=未开始,填满=待审核,其余=录入中
        int status = filled == 0 ? EXAM_NOT_STARTED
                : (filled >= ctx.items.size() ? EXAM_PENDING_AUDIT : EXAM_FILLING);
        updateExam(ctx, status, abnormal, false, null);

        log.info("[报告录入] 保存 reportNo={} 项数={} 已填={} 异常={} 状态={}",
                ctx.report.getReportNo(), rows.size(), filled, abnormal, status);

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
                ctx.report.getReportNo(), filled.size(), ctx.items.size(), abnormal, operId);

        return build(load(reportId));
    }

    /* ==================== 内部 ==================== */

    /** 一次读取里用到的全部上下文,避免每个方法重复查同一批表 */
    private record Context(ReportEntity report, AppointmentEntity appointment,
                           ExamRecordEntity exam, List<PackageItemDetailVo> items,
                           List<ReportItemEntity> existing,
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

        List<PackageItemDetailVo> items = packageMapper.selectItemDetailsByPackageId(appointment.getPackageId());
        if (items == null) {
            items = List.of();
        }

        List<ReportItemEntity> existing = reportItemMapper.selectList(
                new LambdaQueryWrapper<ReportItemEntity>()
                        .eq(ReportItemEntity::getReportId, reportId)
                        .orderByAsc(ReportItemEntity::getSort));

        PackageEntity pkg = packageMapper.selectById(appointment.getPackageId());
        StoreEntity store = appointment.getStoreId() == null
                ? null : storeMapper.selectById(appointment.getStoreId());

        return new Context(report, appointment, exam, items, existing,
                pkg == null ? null : pkg.getName(),
                store == null ? null : store.getName());
    }

    private ReportFillVO build(Context ctx) {
        // 已存结果按 item_id 建索引;历史数据 item_id 为空,按项目名兜底匹配
        Map<Long, ReportItemEntity> byItemId = new LinkedHashMap<>();
        Map<String, ReportItemEntity> byName = new LinkedHashMap<>();
        for (ReportItemEntity item : ctx.existing) {
            if (item.getItemId() != null) {
                byItemId.put(item.getItemId(), item);
            }
            if (StringUtils.hasText(item.getItemName())) {
                byName.putIfAbsent(item.getItemName(), item);
            }
        }

        Map<Long, ReportFillGroupVO.ReportFillGroupVOBuilder> groupBuilders = new LinkedHashMap<>();
        Map<Long, List<ReportFillItemVO>> groupItems = new LinkedHashMap<>();
        Map<Long, int[]> counters = new LinkedHashMap<>();   // [total, filled]

        int filled = 0;
        int abnormal = 0;

        for (PackageItemDetailVo meta : ctx.items) {
            ReportItemEntity saved = byItemId.get(meta.getItemId());
            if (saved == null) {
                saved = byName.get(meta.getItemName());
            }
            String value = saved == null ? null : saved.getResultValue();
            int flag = saved == null || saved.getAbnormalFlag() == null
                    ? ReportItemAnalyzer.NORMAL : saved.getAbnormalFlag();
            boolean hasValue = StringUtils.hasText(value);
            if (hasValue) {
                filled++;
            }
            if (flag != ReportItemAnalyzer.NORMAL) {
                abnormal++;
            }

            ReportFillItemVO vo = ReportFillItemVO.builder()
                    .itemId(meta.getItemId())
                    .itemName(meta.getItemName())
                    .unit(meta.getUnit())
                    .refRange(meta.getRefRange())
                    .resultType(meta.getResultType())
                    .resultValue(value)
                    .abnormalFlag(flag)
                    .abnormalText(ReportItemAnalyzer.flagText(flag))
                    .doctorAdvice(saved == null ? null : saved.getDoctorAdvice())
                    .build();

            Long groupId = meta.getGroupId() == null ? -1L : meta.getGroupId();
            groupItems.computeIfAbsent(groupId, k -> new ArrayList<>()).add(vo);
            int[] c = counters.computeIfAbsent(groupId, k -> new int[]{0, 0});
            c[0]++;
            if (hasValue) {
                c[1]++;
            }
            groupBuilders.computeIfAbsent(groupId, k -> ReportFillGroupVO.builder()
                    .groupId(meta.getGroupId())
                    .groupName(meta.getGroupName()));
        }

        List<ReportFillGroupVO> groups = new ArrayList<>(groupBuilders.size());
        for (Map.Entry<Long, ReportFillGroupVO.ReportFillGroupVOBuilder> e : groupBuilders.entrySet()) {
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
                .totalCount(ctx.items.size())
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
