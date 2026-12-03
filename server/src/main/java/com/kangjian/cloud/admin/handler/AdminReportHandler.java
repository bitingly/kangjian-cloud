package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.report.entity.ReportEntity;
import com.kangjian.cloud.report.mapper.ReportMapper;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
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
 * domain = report → app_report(MIS「报告上传」页).
 *
 * <p>这是一个<b>只读 + 专用上传接口</b>的域:
 * <ul>
 *   <li>列表 / 详情走通用 CRUD:{@code GET /api/admin/report}、{@code GET /api/admin/report/{id}}</li>
 *   <li>文件的写入只走 {@code POST /api/admin/report/{id}/file}(
 *       {@code report.controller.AdminReportController}),
 *       所以新增 / 修改 / 删除一律 400 —— 报告号、体检人这些是体检流程产生的,不能在管理表格里手填</li>
 * </ul>
 *
 * <p>状态口径:看 file_path 有没有值 → 待上传 / 已上传,而不是看 status 列。
 * 改造前生成出来的老数据 status=2 但没有文件,按 status 显示会骗人。
 */
@Component
@RequiredArgsConstructor
public class AdminReportHandler extends AdminCrudHandler<ReportEntity> {

    private static final String PENDING = "待上传";
    private static final String UPLOADED = "已上传";

    /** 关键字要同时匹配报告号和体检人(体检人在 app_appointment),IN 列表兜个上限 */
    private static final int KEYWORD_APPT_LIMIT = 500;

    private final ReportMapper reportMapper;
    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;
    private final SysUserMapper sysUserMapper;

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

    /** 只读:文件上传是专用接口,这里的增删改全部拒绝 */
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
        r.put("status", statusOf(e));
        r.put("fileName", e.getFileName());
        r.put("fileSize", e.getFileSize());
        r.put("uploadedTime", fmt(e.getUploadedTime()));
        r.put("uploadedBy", null);       // fillComputed 里从 sys_user 补
        return r;
    }

    /** 体检人 / 套餐 / 体检日期在预约表,上传人姓名在 sys_user —— 都按 id 集合批量补,不逐行查 */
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

        Set<Long> userIds = ids(entities, ReportEntity::getUploadedBy);
        Map<Long, String> userNames = userIds.isEmpty() ? Collections.emptyMap()
                : sysUserMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, AdminReportHandler::nameOf, (a, b) -> a));

        for (int i = 0; i < entities.size(); i++) {
            ReportEntity e = entities.get(i);
            Map<String, Object> r = rows.get(i);
            AppointmentEntity appt = e.getAppointmentId() == null ? null : appts.get(e.getAppointmentId());
            r.put("customerName", appt == null ? null : appt.getMemberName());
            r.put("packageName", appt == null ? null : pkgNames.get(appt.getPackageId()));
            r.put("examDate", appt == null ? null : fmt(appt.getExamDate()));
            r.put("uploadedBy", e.getUploadedBy() == null ? null : userNames.get(e.getUploadedBy()));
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

    /** 状态不是 status 列:有文件就是已上传 */
    @Override
    protected Integer statusCode(String chinese) {
        return null;
    }

    @Override
    protected void applyStatusFilter(QueryWrapper<ReportEntity> wrapper, String chinese) {
        if (!StringUtils.hasText(chinese)) {
            return;
        }
        switch (chinese.trim()) {
            case PENDING -> wrapper.and(w -> w.isNull("file_path").or().eq("file_path", ""));
            case UPLOADED -> wrapper.isNotNull("file_path").ne("file_path", "");
            default -> throw new BizException("「状态」不支持的值: " + chinese
                    + "(可选: " + PENDING + " / " + UPLOADED + ")");
        }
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

    private static String statusOf(ReportEntity e) {
        return StringUtils.hasText(e.getFilePath()) ? UPLOADED : PENDING;
    }

    private static String nameOf(SysUser user) {
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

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
