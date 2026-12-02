package com.kangjian.cloud.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.service.AppointmentCreateService;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.checkin.service.CheckinService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.report.service.ReportGenerateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理端现场操作:签到核销、叫号队列、报告重试。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminOpsService {

    /** 队列状态 → 前端展示文案(前端按中文判断"检查中/等待中") */
    private static final Map<Integer, String> QUEUE_STATUS = Map.of(
            0, "等待中",
            1, "已叫号",
            2, "检查中",
            3, "已完成");

    private final CheckinMapper checkinMapper;
    private final AppointmentMapper appointmentMapper;
    private final PackageMapper packageMapper;
    private final CheckinService checkinService;
    private final ReportGenerateService reportGenerateService;

    /* ==================== 叫号队列 ==================== */

    /** 当天全部签到记录,按排队号升序 */
    public List<Map<String, Object>> queueList() {
        List<CheckinEntity> rows = checkinMapper.selectList(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getCheckinDate, LocalDate.now())
                .orderByAsc(CheckinEntity::getQueueNo));
        if (rows.isEmpty()) {
            return List.of();
        }

        Map<Long, AppointmentEntity> apptMap = appointmentMapper.selectBatchIds(
                        rows.stream().map(CheckinEntity::getAppointmentId).distinct().toList())
                .stream().collect(Collectors.toMap(AppointmentEntity::getId, Function.identity(), (a, b) -> a));

        Map<Long, PackageEntity> pkgMap = apptMap.values().isEmpty()
                ? Map.of()
                : packageMapper.selectBatchIds(
                        apptMap.values().stream().map(AppointmentEntity::getPackageId).distinct().toList())
                .stream().collect(Collectors.toMap(PackageEntity::getId, Function.identity(), (a, b) -> a));

        List<Map<String, Object>> list = new ArrayList<>(rows.size());
        for (CheckinEntity c : rows) {
            AppointmentEntity a = apptMap.get(c.getAppointmentId());
            PackageEntity p = a == null ? null : pkgMap.get(a.getPackageId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("seqNo", c.getQueueNo());
            m.put("customerName", a == null ? "" : a.getMemberName());
            m.put("packageName", p == null ? "" : p.getName());
            m.put("status", QUEUE_STATUS.getOrDefault(
                    c.getQueueStatus() == null ? 0 : c.getQueueStatus(), "等待中"));
            list.add(m);
        }
        return list;
    }

    /** 叫号:置为检查中;已完成的不回退 */
    public void callQueue(Long id) {
        CheckinEntity c = requireCheckin(id);
        if (c.getQueueStatus() != null && c.getQueueStatus() >= 2) {
            return;
        }
        c.setQueueStatus(2);
        c.setCallTime(LocalDateTime.now());
        checkinMapper.updateById(c);
        log.info("[MIS叫号] id={} queueNo={}", id, c.getQueueNo());
    }

    /**
     * 完成:置为已完成,并生成体检报告。
     * <p>
     * 报告生成是幂等的(一次体检只出一份),所以重复点"完成"不会重复出报告,
     * 只会在第一次真正写入,后续直接返回已存在的那份。
     *
     * @return reportNo / itemCount / abnormalCount / alreadyExisted,前端提示用
     */
    public Map<String, Object> finishQueue(Long id, Long operId) {
        CheckinEntity c = requireCheckin(id);
        c.setQueueStatus(3);
        checkinMapper.updateById(c);

        ReportGenerateService.GenerateResult result = reportGenerateService.generate(c.getAppointmentId(), operId);
        log.info("[MIS叫号] 完成 id={} queueNo={} reportNo={} 项数={} 异常={}",
                id, c.getQueueNo(), result.reportNo(), result.itemCount(), result.abnormalCount());

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("queueNo", c.getQueueNo());
        m.put("reportNo", result.reportNo());
        m.put("itemCount", result.itemCount());
        m.put("abnormalCount", result.abnormalCount());
        m.put("alreadyExisted", result.alreadyExisted());
        return m;
    }

    /* ==================== 签到核销 ==================== */

    /**
     * 按签到码核销。
     * 支持三种码:今日排队号(已签到则直接返回信息)、完整预约单号、6 位签到码(预约单号后 6 位,只在当天有效)。
     */
    public Map<String, Object> checkinByCode(String code, Long operId) {
        if (!StringUtils.hasText(code)) {
            throw new BizException("请输入签到码");
        }
        String v = code.trim();

        // 1. 今日排队号:已经签过,直接回显
        CheckinEntity exist = checkinMapper.selectOne(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getQueueNo, v)
                .eq(CheckinEntity::getCheckinDate, LocalDate.now())
                .last("limit 1"));
        if (exist != null) {
            return describe(exist);
        }

        // 2. 完整预约单号:执行签到(内部校验状态、日期与幂等)
        AppointmentEntity appt = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getApptNo, v)
                .last("limit 1"));
        if (appt == null) {
            // 3. 6 位签到码 = 预约单号后 6 位。签到码只在当天有效,不跨日期找,避免同尾号串单
            List<AppointmentEntity> matched = appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                    .eq(AppointmentEntity::getExamDate, LocalDate.now())
                    .in(AppointmentEntity::getStatus, 0, 3)
                    .apply("appt_no LIKE {0}", "%" + v)
                    .last("limit 2"));
            if (matched.size() > 1) {
                throw new BizException("签到码重复,请让顾客出示完整预约单号");
            }
            appt = matched.isEmpty() ? null : matched.get(0);
        }
        if (appt == null) {
            throw new BizException("签到码无效:当天待体检的预约里找不到该码");
        }
        CheckinEntity c = checkinService.checkinByAdmin(appt.getId(), operId);
        log.info("[MIS签到] 核销成功 apptNo={} queueNo={} operId={}", appt.getApptNo(), c.getQueueNo(), operId);
        return describe(c);
    }

    /** 今日待签到列表:当天待体检/已改约、且尚未签到的预约 */
    public List<Map<String, Object>> todayPendingList() {
        LocalDate today = LocalDate.now();
        List<AppointmentEntity> appts = appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getExamDate, today)
                .in(AppointmentEntity::getStatus, 0, 3)
                .orderByAsc(AppointmentEntity::getTimeSlot)
                .orderByAsc(AppointmentEntity::getId));
        if (appts.isEmpty()) {
            return List.of();
        }

        Map<Long, CheckinEntity> checked = checkinMapper.selectList(new LambdaQueryWrapper<CheckinEntity>()
                        .eq(CheckinEntity::getCheckinDate, today))
                .stream().collect(Collectors.toMap(CheckinEntity::getAppointmentId, Function.identity(), (a, b) -> a));

        Map<Long, PackageEntity> pkgMap = packageMapper.selectBatchIds(
                        appts.stream().map(AppointmentEntity::getPackageId).distinct().toList())
                .stream().collect(Collectors.toMap(PackageEntity::getId, Function.identity(), (a, b) -> a));

        List<Map<String, Object>> list = new ArrayList<>(appts.size());
        for (AppointmentEntity a : appts) {
            CheckinEntity c = checked.get(a.getId());
            PackageEntity p = pkgMap.get(a.getPackageId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("customerName", a.getMemberName());
            m.put("phone", a.getMemberPhone());
            m.put("packageName", p == null ? "" : p.getName());
            // 签到码始终是"预约单号后 6 位",已签到也不会变成排队号(A001 是队列号,不是签到码)
            m.put("checkinCode", AppointmentCreateService.checkinCode(a.getApptNo()));
            m.put("queueNo", c == null ? "" : c.getQueueNo());
            m.put("checkinTime", c == null ? "" : c.getCheckinTime());
            m.put("status", c == null ? "待签到" : "已签到");
            list.add(m);
        }
        return list;
    }

    /* ==================== 内部 ==================== */

    private CheckinEntity requireCheckin(Long id) {
        CheckinEntity c = checkinMapper.selectById(id);
        if (c == null) {
            throw new BizException("队列记录不存在");
        }
        return c;
    }

    private Map<String, Object> describe(CheckinEntity c) {
        AppointmentEntity a = appointmentMapper.selectById(c.getAppointmentId());
        PackageEntity p = a == null ? null : packageMapper.selectById(a.getPackageId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("queueNo", c.getQueueNo());
        m.put("customerName", a == null ? "" : a.getMemberName());
        m.put("packageName", p == null ? "" : p.getName());
        m.put("checkinTime", c.getCheckinTime());
        return m;
    }
}
