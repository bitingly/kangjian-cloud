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
 *
 * 规则:
 *  ① 只能签自己的预约,且必须【待体检】或【已改约】(已取消/已完成都不行 —— 改约只是换了日期时段,
 *     人还是要来体检的,所以 status=3 必须放行);
 *  ② 只能【体检当天】签到(提前/过期都不行 —— 真实体检中心就是这么卡的);
 *  ③ uk_checkin_appt 唯一索引:一次预约只能签一次(重复点不会重复发排队号);
 *  ④ 排队号 = 当天【该门店】已签到人数 + 1,格式 A012。
 *
 * ★ P1-3:排队号要按门店独立编号
 *   app_checkin 原来没有 store_id,只能查"全表当天签到数",结果中心店 A001、高新店 A002,
 *   两家店的号连在一起,前台按号叫号必然乱。现在把 store_id / checkin_date 冗余到签到表,
 *   按 (store_id, checkin_date) 计数,(store_id, checkin_date, queue_no) 建唯一索引。
 *
 * ★ P1-3 并发重号:不用分布式锁,用「唯一索引 + 撞了就 +1 重试」
 *   两个不同门店/不同预约同时签到,可能都算出 A006;唯一索引只让一个成功,
 *   另一个捕 DuplicateKeyException 后换成 A007 再试(最多 32 次)。
 *   取舍:号段可能因为失败重试出现"空洞"(A006 被抢后本单变成 A007),但绝不会重号;
 *   相比 Redis/分布式锁,不引入新组件、不跨机器,代价只是极端并发下多一次 insert。
 *
 * ★ P1-4 同一预约并发签到:进门先对预约行 SELECT ... FOR UPDATE
 *   同一张预约的并发请求在这里串行;第二个拿到锁时第一个已提交,
 *   后面的"查签到记录"一定能看到它,于是直接返回原排队号 —— 不会撞 uk_checkin_appt 报 500。
 *
 * ★ 事务隔离级别显式降到 READ_COMMITTED(只影响这一个事务)
 *   MySQL 默认 REPEATABLE READ:事务里第一次普通 SELECT 就固定了快照,
 *   "锁等别人提交之后再查签到记录"仍可能看不到别人刚提交的那行(快照还是旧的)。
 *   READ_COMMITTED 每条语句读最新已提交数据 → 并发判定和"撞号 +1 重试"都按最新数据算,
 *   而且它不加间隙锁,避免两个不同预约同时抢号时的死锁。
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
        Long customerId = UserContext.getUserId();

        // ★ P1-4:锁预约行。同一张预约的并发签到在这里排队,不会两个都走到 insert
        AppointmentEntity appt = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getId, appointmentId)
                .eq(AppointmentEntity::getCustomerId, customerId)
                .last("limit 1 for update"));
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

        // ★ P1-3:排队号按【门店 + 当天】独立统计
        int baseSeq = nextSeq(appt.getStoreId(), today);

        for (int attempt = 0; attempt < MAX_QUEUE_RETRY; attempt++) {
            CheckinEntity c = new CheckinEntity();
            c.setAppointmentId(appt.getId());
            c.setStoreId(appt.getStoreId());
            c.setCheckinDate(today);
            c.setCheckinTime(LocalDateTime.now());
            c.setCheckinType(1);                                   // 1 扫码
            c.setQueueNo(formatQueueNo(baseSeq + attempt));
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
     * ★ P1-5:原来 list() 对每条预约调一次 findByAppointmentId → 20 条预约 20 次 SQL,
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
