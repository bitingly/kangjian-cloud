package com.kangjian.cloud.checkin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 到店签到。
 * <p>
 * 业务规则:
 * 1. 只能签本人的预约,状态必须是 1(待体检) 或 3(已改约);
 * 2. 只能在预约日期当天签到;
 * 3. 一次预约只能签一次,由 uk_checkin_appt 兜底;
 * 4. 排队号按 (store_id, checkin_date) 独立计数,格式 A001。
 * <p>
 * 并发控制:
 * - 签到前对预约行 SELECT ... FOR UPDATE,同一预约的请求串行化;
 * - 排队号冲突由 uk_checkin_store_date_queue 拦截,捕获 DuplicateKeyException 后 +1 重试
 *   (上限 32 次;号段可能不连续,但不会重号);
 * - 事务隔离级别 READ_COMMITTED,保证重试读到最新已提交记录,且不加间隙锁。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckinService {

    /** 排队号最多重试次数:只有同店同一天的并发签到抢到同一个号时才用得到 */
    private static final int MAX_QUEUE_RETRY = 32;

    /** 可签到的预约状态:0 待体检 / 3 已改约 */
    private static final List<Integer> CHECKINABLE_STATUS = List.of(0, 3);

    private final AppointmentMapper appointmentMapper;
    private final CheckinMapper checkinMapper;

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public CheckinEntity checkin(Long appointmentId) {
        return doCheckin(appointmentId, UserContext.getUserId(), 1, null);
    }

    /** 管理端核销:不校验预约归属(前台代客签到),签到类型记为 3 手工 */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public CheckinEntity checkinByAdmin(Long appointmentId, Long operId) {
        return doCheckin(appointmentId, null, 3, operId);
    }

    /**
     * 签到核心流程。
     * customerId 非空时校验预约归属;管理端传 null 跳过。
     */
    private CheckinEntity doCheckin(Long appointmentId, Long customerId, int checkinType, Long operId) {
        LambdaQueryWrapper<AppointmentEntity> q = new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, appointmentId);
        if (customerId != null) {
            q.eq(AppointmentEntity::getCustomerId, customerId);
        }
        // 锁预约行。同一张预约的并发签到在这里排队,不会两个都走到 insert
        AppointmentEntity appt = appointmentMapper.selectOne(q.last("limit 1 for update"));
        if (appt == null) {
            throw new BizException("预约不存在");
        }
        if (!CHECKINABLE_STATUS.contains(appt.getStatus())) {
            throw new BizException("该预约不是待体检状态,无法签到");
        }

        // 幂等:已经签到过 → 直接返回原记录
        CheckinEntity exist = findByAppointmentId(appt.getId());
        if (exist != null) {
            log.info("[签到] 重复签到,返回原排队号 apptNo={} queueNo={}", appt.getApptNo(), exist.getQueueNo());
            return exist;
        }

        LocalDate today = LocalDate.now();
        if (!today.equals(appt.getExamDate())) {
            throw new BizException("只能在体检当天签到,您的预约日期是 " + appt.getExamDate());
        }

        // 排队号按【门店 + 当天】独立统计
        int baseSeq = nextSeq(appt.getStoreId(), today);

        for (int attempt = 0; attempt < MAX_QUEUE_RETRY; attempt++) {
            CheckinEntity c = new CheckinEntity();
            c.setAppointmentId(appt.getId());
            c.setStoreId(appt.getStoreId());
            c.setCheckinDate(today);
            c.setCheckinTime(LocalDateTime.now());
            c.setCheckinType(checkinType);
            c.setQueueNo(formatQueueNo(baseSeq + attempt));
            c.setQueueStatus(0);
            c.setOperId(operId);
            try {
                checkinMapper.insert(c);
                log.info("[签到] 成功 apptNo={} member={} storeId={} queueNo={}",
                        appt.getApptNo(), appt.getMemberName(), appt.getStoreId(), c.getQueueNo());
                return c;
            } catch (DuplicateKeyException e) {
                // 两种唯一索引冲突,处理方式不同:
                // ① uk_checkin_appt:这张预约已经签过了(并发/重复点击)→ 回查并返回已有记录,不报错
                CheckinEntity concurrent = findByAppointmentId(appt.getId());
                if (concurrent != null) {
                    log.info("[签到] 并发重复签到,返回已有排队号 apptNo={} queueNo={}",
                            appt.getApptNo(), concurrent.getQueueNo());
                    return concurrent;
                }
                // ② uk_checkin_store_date_queue:同店同一天的这个号被别的预约抢了 → 号 +1 再试
                log.warn("[签到] 排队号冲突,换下一个号重试 apptNo={} queueNo={} attempt={}",
                        appt.getApptNo(), c.getQueueNo(), attempt + 1);
            }
        }
        throw new BizException("当前签到人数较多,请稍后重试");
    }

    /** 当天该门店已有多少条签到 → 下一个号从 +1 开始 */
    private int nextSeq(Long storeId, LocalDate date) {
        Long countToday = checkinMapper.selectCount(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getStoreId, storeId)
                .eq(CheckinEntity::getCheckinDate, date));
        return (countToday == null ? 0 : countToday.intValue()) + 1;
    }

    private static String formatQueueNo(int seq) {
        return String.format("A%03d", seq);
    }

    /** 查某个预约有没有签到(给 VO 用) */
    public CheckinEntity findByAppointmentId(Long appointmentId) {
        return checkinMapper.selectOne(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getAppointmentId, appointmentId)
                .last("limit 1"));
    }

    /**
     * 批量查签到记录(预约列表用)。
     * 原来 list() 对每条预约调一次 findByAppointmentId → 20 条预约 20 次 SQL,
     *   现在一次 in(...) 查完,做成 Map 传进 VO 组装。
     */
    public Map<Long, CheckinEntity> mapByAppointmentIds(Collection<Long> appointmentIds) {
        if (appointmentIds == null || appointmentIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<CheckinEntity> rows = checkinMapper.selectList(new LambdaQueryWrapper<CheckinEntity>()
                .in(CheckinEntity::getAppointmentId, appointmentIds));
        return rows.stream()
                .collect(Collectors.toMap(CheckinEntity::getAppointmentId, c -> c, (a, b) -> a));
    }
}
