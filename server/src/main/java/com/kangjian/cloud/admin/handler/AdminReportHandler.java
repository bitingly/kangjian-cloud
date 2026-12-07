package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.exam.entity.ExamRecordEntity;
import com.kangjian.cloud.exam.mapper.ExamRecordMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * domain = report → app_report(MIS「报告管理」页).
 *
 * <p>这是一个<b>只读 + 专用动作接口</b>的域:
 * <ul>
 *   <li>列表 / 详情走通用 CRUD:{@code GET /api/admin/report}、{@code GET /api/admin/report/{id}}</li>
 *   <li>录入 / 审核 / 导出走 {@code report.controller.AdminReportController},
 *       所以这里的增 / 改 / 删一律 400 —— 报告号、体检人这些是体检流程产生的,不能在管理表格里手填</li>
 * </ul>
 *
 * <p>状态口径只有一个来源:{@code app_exam_record.status}
 * (0 未开始 / 1 录入中 / 2 待审核 / 3 已审核)。
 * 旧实现看 app_report.file_path 有没有值来显示"待上传 / 已上传"——PDF 下线后那套语义已废弃,
 * 报告也就只剩"录入推进到哪一步"这一个维度。
 */
@Component
@RequiredArgsConstructor
public class AdminReportHandler extends AdminCrudHandler<ReportEntity> {

    /** 体检记录状态 = 报告推进到哪一步 */
    private static final Map<String, Integer> EXAM_STATUS = dict(
            "未开始", 0, "录入中", 1, "待审核", 2, "已审核", 3);
    private static final Map<Integer, String> EXAM_STATUS_TEXT = invert(EXAM_STATUS);

    /** 关键字要同时匹配报告号和体检人(体检人在 app_appointment),IN 列表兜个上限 */
    private static final int KEYWORD_APPT_LIMIT = 500;

    private final ReportMapper reportMapper;
    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;
    private final ExamRecordMapper examRecordMapper;

    @Override
    public String domain() {
        return "report";
    }

    @Override
    protected String label() {
        return "报告";
    }

    @Override
    protected BaseMapper<ReportEntity> mapper() {
        return reportMapper;
    }

    @Override
    protected ReportEntity newEntity() {
        return new ReportEntity();
    }

    @Override
    protected Long idOf(ReportEntity entity) {
        return entity.getId();
    }

    /** 只读:录入 / 审核 / 导出都是专用接口,这里的增删改全部拒绝 */
    @Override
    protected boolean readonly() {
        return true;
    }

    @Override
    protected Map<String, Object> toVO(ReportEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("reportNo", e.getReportNo());
        r.put("customerName", null);     // fillComputed 里从预约补
        r.put("packageName", null);      // fillComputed 里从套餐补
        r.put("examDate", null);         // fillComputed 里从预约补
        r.put("status", null);           // fillComputed 里从体检记录补
        r.put("abnormalCount", null);    // 同上
        r.put("generatedTime", fmt(e.getGeneratedTime()));
        return r;
    }

    /** 体检人 / 套餐 / 体检日期在预约表,录入状态与异常数在体检记录表 —— 都按 id 集合批量补,不逐行查 */
    @Override
    protected void fillComputed(List<ReportEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        Set<Long> apptIds = ids(entities, ReportEntity::getAppointmentId);
        Map<Long, AppointmentEntity> appts = apptIds.isEmpty() ? Collections.emptyMap()
                : appointmentMapper.selectBatchIds(apptIds).stream()
                        .collect(Collectors.toMap(AppointmentEntity::getId, a -> a, (a, b) -> a));

        Set<Long> pkgIds = new HashSet<>();
        for (AppointmentEntity appt : appts.values()) {
            if (appt.getPackageId() != null) {
                pkgIds.add(appt.getPackageId());
            }
        }
        Map<Long, String> pkgNames = pkgIds.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectBatchIds(pkgIds).stream()
                        .collect(Collectors.toMap(PackageEntity::getId, PackageEntity::getName, (a, b) -> a));

        Set<Long> examIds = ids(entities, ReportEntity::getExamRecordId);
        Map<Long, ExamRecordEntity> exams = examIds.isEmpty() ? Collections.emptyMap()
                : examRecordMapper.selectBatchIds(examIds).stream()
                        .collect(Collectors.toMap(ExamRecordEntity::getId, Function.identity(), (a, b) -> a));

        for (int i = 0; i < entities.size(); i++) {
            ReportEntity e = entities.get(i);
            Map<String, Object> r = rows.get(i);
            AppointmentEntity appt = e.getAppointmentId() == null ? null : appts.get(e.getAppointmentId());
            ExamRecordEntity exam = e.getExamRecordId() == null ? null : exams.get(e.getExamRecordId());
            r.put("customerName", appt == null ? null : appt.getMemberName());
            r.put("packageName", appt == null ? null : pkgNames.get(appt.getPackageId()));
            r.put("examDate", appt == null ? null : fmt(appt.getExamDate()));
            // 体检记录缺失(极早期数据)按"未开始"显示,不编一个已完成
            r.put("status", labelOf(EXAM_STATUS_TEXT, exam == null || exam.getStatus() == null
                    ? 0 : exam.getStatus()));
            r.put("abnormalCount", exam == null ? 0 : exam.getAbnormalCount());
        }
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, ReportEntity entity) {
        // 只读域,不会被调用(readonly() 已经在基类里拒绝了增删改)
    }

    /**
     * 基础关键字查询对单表生效,而「体检人」在 app_appointment,所以这里返回空清单,
     * 由 {@link #applyExtraFilter} 一次拼好「报告号 OR 本页命中的体检人」。
     */
    @Override
    protected List<String> keywordColumns() {
        return List.of();
    }

    /** 状态在体检记录上,不在 app_report —— 由 applyStatusFilter 覆盖 */
    @Override
    protected Integer statusCode(String chinese) {
        return null;
    }

    /**
     * 状态过滤:报告没有自己的状态列,推进到哪一步看体检记录。
     *
     * <p>用子查询而不是先查 id 再 IN:体检记录与报告是一对一(uk_report_exam),
     * 子查询能走 app_exam_record 的主键/状态索引,也省掉一次往返与可能的 IN 列表过长。
     * 状态码来自内部字典,不是用户输入,但仍用 {@code {0}} 占位符而不是字符串拼接。
     */
    @Override
    protected void applyStatusFilter(QueryWrapper<ReportEntity> wrapper, String chinese) {
        if (!StringUtils.hasText(chinese)) {
            return;
        }
        Integer code = statusOf(EXAM_STATUS, chinese);
        wrapper.apply("exam_record_id IN (SELECT id FROM app_exam_record WHERE status = {0})", code);
    }

    /**
     * 关键字:报告号 / 体检人。
     * 体检人先按 member_name 查出预约 id(参数绑定,不拼 SQL),再用 IN 过滤报告,
     * 查不到就只按报告号匹配 —— 不会退化成"无条件"。
     */
    @Override
    protected void applyExtraFilter(QueryWrapper<ReportEntity> wrapper, AdminCrudQuery query) {
        String keyword = query.getKeyword() == null ? null : query.getKeyword().trim();
        if (!StringUtils.hasText(keyword)) {
            return;
        }
        List<Long> apptIds = appointmentMapper.selectList(new QueryWrapper<AppointmentEntity>()
                        .select("id")
                        .like("member_name", keyword)
                        .last("limit " + KEYWORD_APPT_LIMIT))
                .stream().map(AppointmentEntity::getId).filter(Objects::nonNull).toList();
        wrapper.and(w -> {
            w.like("report_no", keyword);
            if (!apptIds.isEmpty()) {
                w.or().in("appointment_id", apptIds);
            }
        });
    }

    /** 取一批实体的某个 id 字段(去 null) */
    private static Set<Long> ids(List<ReportEntity> entities, Function<ReportEntity, Long> getter) {
        Set<Long> set = new HashSet<>();
        for (ReportEntity e : entities) {
            Long id = getter.apply(e);
            if (id != null) {
                set.add(id);
            }
        }
        return set;
    }
}
