package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.kangjian.cloud.appointment.dto.AppointmentCreateDTO;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.vo.AppointmentVO;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.entity.OrderItemEntity;
import com.kangjian.cloud.order.mapper.OrderItemMapper;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 约号(体检预约,实名制)。
 *
 * 业务:已支付订单 → 填体检人(姓名+身份证+手机号)+ 日期时段 → 扣号源 → 生成预约单 → 订单 1→2
 *
 * 要实名的原因：
 *   体检中心到店要用身份证核验"来的人就是预约的人",只有签到码不行 —— 谁都能拿着别人的码去
 *
 * 关键点:
 *  ① 只有已支付订单能约;② 幂等按 order_id;
 *  ③ 订单 1→2 用条件更新【抢占】—— 一单只能被一个并发请求约走,这是防重复占号的第一道关;
 *  ④ 号源条件更新防超卖;
 *  ⑤ 同一体检人同一天同一门店不能重复预约(防重复占号);
 *  ⑥ 身份证只存脱敏值,不存明文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentCreateService {

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AppointmentMapper appointmentMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ScheduleMapper scheduleMapper;
    private final PackageMapper packageMapper;
    private final StoreMapper storeMapper;
    /** "同一体检人同一天同一门店不能重复预约" —— 和改约共用同一条规则 */
    private final AppointmentDuplicateChecker duplicateChecker;

    @Transactional(rollbackFor = Exception.class)
    public AppointmentVO create(AppointmentCreateDTO dto) {
        Long customerId = UserContext.getUserId();

        // ① 查订单(双条件,防越权)
        OrderEntity order = orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, dto.getOrderNo())
                .eq(OrderEntity::getCustomerId, customerId)
                .last("limit 1"));
        if (order == null) {
            throw new BizException("订单不存在");
        }

        // ② 幂等:这单已经约过 → 返回那张预约单
        // 只算"还有效"的预约(0待体检/1已完成/3已改约):已取消(2)的不算,
        //   否则用户取消预约后想重新预约,会被幂等逻辑直接返回那张已取消的单
        AppointmentEntity exist = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderId, order.getId())
                .in(AppointmentEntity::getStatus, AppointmentDuplicateChecker.ACTIVE_STATUS)
                .last("limit 1"));
        if (exist != null) {
            log.info("[预约] 幂等命中 orderNo={} apptNo={}", order.getOrderNo(), exist.getApptNo());
            return toVO(exist, order);
        }

        // ③ 状态机
        if (!Integer.valueOf(1).equals(order.getStatus())) {
            throw new BizException("只有已支付的订单可以预约体检");
        }

        // ④ 抢占订单:1 已支付待约号 → 2 已预约待体检(CAS)
        //
        // 为什么非有不可:② 是"先查后插",V9 又删掉了 uk_appt_order_item,
        //   同一单的两个并发请求会同时查不到预约 → 各自扣一个号、各插一条预约单,
        //   一次体检占掉两个号、(也算两次销量)。数据库里没有别的东西能阻止它。
        //
        // 条件更新把"这一单只能被一个请求约走"变成原子事实:
        //   谁把它从 1 改成 2,谁才有资格继续扣号源、写预约单;
        //   另一个 UPDATE 0 行 → 立刻放弃,号源一点不浪费。
        //   放在扣号源【之前】,输的一方就不用先占了号再回滚。
        //   后面任何一步失败(BizException / 号满 / 插单失败)都会连这次 UPDATE 一起回滚,
        //   不会把订单卡在 2 上 —— 这正是它能替代 @Transactional 里"先查后插"的原因。
        OrderEntity claim = new OrderEntity();
        claim.setStatus(2);
        int won = orderMapper.update(claim, new LambdaUpdateWrapper<OrderEntity>()
                .eq(OrderEntity::getId, order.getId())
                .eq(OrderEntity::getStatus, 1));
        if (won == 0) {
            // 抢输了:对面的兄弟请求已经约走 —— 把它写下的预约单返回去,
            // 用户连点两下只会看到一个结果,而不是"第一下成功、第二下报错"
            AppointmentEntity winner = findActiveByOrderIdForUpdate(order.getId());
            if (winner != null) {
                log.info("[预约] 并发抢占失败,返回已生成的预约 orderNo={} apptNo={}",
                        order.getOrderNo(), winner.getApptNo());
                return toVO(winner, order);
            }
            // 不是并发,是订单状态被别的链路改掉了(退款/超时关单)
            throw new BizException("订单状态已变化,请刷新页面后重试");
        }

        // ⑤ 体检人(姓名 + 身份证 + 手机号),用于门店核验与防重复预约
        String memberName = dto.getMemberName().trim();
        String phone = dto.getPhone().trim();
        String idCardMask = maskIdCard(dto.getIdCard());

        // ⑥ 取订单明细第一条(一单一套餐一人)
        List<OrderItemEntity> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItemEntity>()
                .eq(OrderItemEntity::getOrderId, order.getId())
                .orderByAsc(OrderItemEntity::getId)
                .last("limit 1"));
        if (items.isEmpty()) {
            throw new BizException("订单没有体检项目");
        }
        OrderItemEntity item = items.get(0);

        // ⑦ 解析日期 + 找号源
        LocalDate examDate;
        try {
            examDate = LocalDate.parse(dto.getDate().trim());
        } catch (DateTimeParseException e) {
            throw new BizException("体检日期格式不正确");
        }

        // ⑧ 同一体检人同一天同门店不能重复预约(实名制的业务规则,和改约共用)
        duplicateChecker.assertNoDuplicate(order.getStoreId(), examDate, memberName, phone, null);

        ScheduleEntity schedule = scheduleMapper.selectOne(new LambdaQueryWrapper<ScheduleEntity>()
                .eq(ScheduleEntity::getPackageId, item.getPackageId())
                .eq(ScheduleEntity::getStoreId, order.getStoreId())
                .eq(ScheduleEntity::getExamDate, examDate)
                .eq(ScheduleEntity::getTimeSlot, dto.getTimeSlot())
                .eq(ScheduleEntity::getStatus, 1)
                .last("limit 1"));
        if (schedule == null) {
            throw new BizException("该日期时段不可预约,请换一个");
        }

        // ⑨ 扣号源
        if (scheduleMapper.book(schedule.getId(), 1) == 0) {
            throw new BizException("该时段已约满,请换一个时段");
        }

        // ⑩ 生成预约单(实名信息:姓名全文 + 身份证脱敏 + 手机号)
        AppointmentEntity appt = new AppointmentEntity();
        appt.setApptNo(nextApptNo());
        appt.setOrderId(order.getId());
        appt.setOrderItemId(item.getId());
        appt.setCustomerId(customerId);
        appt.setMemberName(memberName);
        appt.setMemberIdCardMask(idCardMask);
        appt.setMemberPhone(phone);
        appt.setStoreId(order.getStoreId());
        appt.setPackageId(item.getPackageId());
        appt.setScheduleId(schedule.getId());
        appt.setExamDate(examDate);
        appt.setTimeSlot(dto.getTimeSlot());
        appt.setStatus(0);
        appointmentMapper.insert(appt);

        // 订单 1→2 已经在第 ④ 步用 CAS 做过了,这里不要再回写 ——
        //   再来一次 updateById(status=2) 是无条件的,会把"并发的另一次取消/退款"覆盖掉
        log.info("[预约] 成功 apptNo={} orderNo={} member={} date={} slot={}",
                appt.getApptNo(), order.getOrderNo(), appt.getMemberName(), examDate, dto.getTimeSlot());
        return toVO(appt, order);
    }

    /**
     * 查这张订单"还有效"的预约(0 待体检 / 1 已完成 / 3 已改约),加锁读。
     * <p>
     * 只有并发抢占失败的那条分支用得上,而且必须加锁读:
     * 本事务的读视图在方法开头读订单那一刻就固定了(REPEATABLE READ),
     * 抢赢的一方是【之后】才提交的,普通 SELECT 用旧快照看不到它刚插入的预约单 ——
     * 结果就是输的一方明明该返回那张单,却误报"状态已变化"。
     * FOR UPDATE 是当前读,能拿到最新已提交版本。(此时对方已提交,不会真阻塞)
     */
    private AppointmentEntity findActiveByOrderIdForUpdate(Long orderId) {
        return appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderId, orderId)
                .in(AppointmentEntity::getStatus, AppointmentDuplicateChecker.ACTIVE_STATUS)
                .last("limit 1 for update"));
    }

    /** 手机号脱敏 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    /**
     * 身份证脱敏:110101199003071234 → 110********1234。
     *
     * 只留前 3 后 4,中间固定 8 个星号:落库长度恒为 15,不会超 member_id_card_mask VARCHAR(20)
     * 绝不落明文(《个人信息保护法》把身份证算敏感个人信息);也不在这里校验 18 位,
     *   护照/港澳台证件也要能填(见 AppointmentCreateDTO 的注释)
     */
    static String maskIdCard(String idCard) {
        if (idCard == null) {
            return null;
        }
        String s = idCard.trim().toUpperCase();
        if (s.isEmpty()) {
            return null;
        }
        if (s.length() <= 8) {
            // 太短没法"留头留尾",整段打码,也不落明文
            return "****";
        }
        return s.substring(0, 3) + "********" + s.substring(s.length() - 4);
    }

    private String nextApptNo() {
        return "AP" + LocalDateTime.now().format(NO_FMT)
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

    /** 签到码 = 预约单号后 6 位。C 端展示、管理端核销都用这一个规则,别各自拼 */
    public static String checkinCode(String apptNo) {
        if (apptNo == null || apptNo.length() < 6) {
            return apptNo;
        }
        return apptNo.substring(apptNo.length() - 6);
    }

    static String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case 0 -> "待体检";
            case 1 -> "已完成";
            case 2 -> "已取消";
            case 3 -> "已改约";
            default -> "未知";
        };
    }

    private AppointmentVO toVO(AppointmentEntity a, OrderEntity o) {
        PackageEntity pkg = a.getPackageId() == null ? null : packageMapper.selectById(a.getPackageId());
        StoreEntity store = a.getStoreId() == null ? null : storeMapper.selectById(a.getStoreId());
        return AppointmentVO.builder()
                .id(a.getId())
                .apptNo(a.getApptNo())
                .checkinCode(checkinCode(a.getApptNo()))
                .orderNo(o == null ? null : o.getOrderNo())
                .examDate(a.getExamDate())
                .timeSlot(a.getTimeSlot())
                .storeName(store == null ? null : store.getName())
                .packageId(a.getPackageId())
                .storeId(a.getStoreId())
                .packageName(pkg == null ? null : pkg.getName())
                .memberName(a.getMemberName())
                .memberPhone(maskPhone(a.getMemberPhone()))
                .memberIdCard(a.getMemberIdCardMask())
                .status(a.getStatus())
                .statusText(statusText(a.getStatus()))
                .createTime(a.getCreateTime())
                .build();
    }
}
