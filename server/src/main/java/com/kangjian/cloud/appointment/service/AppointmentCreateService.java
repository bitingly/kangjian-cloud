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
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 约号(体检预约,实名制)。
 *
 * <p>业务:已支付订单 → 填体检人(姓名+身份证+手机号)+ 日期时段 → 扣号源 → 生成预约单 → 订单 1→2
 *
 * <p>要实名是因为体检中心到店要用身份证核验"来的人就是预约的人",只凭签到码谁都能拿别人的码去。
 *
 * <p><b>约号的粒度是【订单明细】,不是订单。</b>一条明细 = 一个套餐 = 一个人次,
 * 一单买多个套餐(购物车允许)时每条明细都要各自约一次。
 * 旧实现只取明细第一条并用「订单 1→2 的条件更新」防并发,粒度是订单 ——
 * 结果一单多套餐时第二条明细永远约不上号,钱却已经付了。
 *
 * <p>并发与一致性上有四道关:只有已支付订单能约、明细级幂等(同一条明细已有有效预约就直接返回)、
 * 号源条件更新防超卖、同一体检人同一天同一门店不能重复预约。
 * 「一条明细最多一张有效预约」最终由 {@code uk_appt_active_order_item}(V31 的生成列唯一索引)
 * 在数据库层保证 —— 取消后生成列变 NULL,所以取消后仍可重新预约。
 * 身份证只存脱敏值。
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
    /** 号源扣减走 Redis 预扣 + 库兜底,不直接调 mapper */
    private final ScheduleStockService scheduleStockService;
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

        // ② 状态机:已支付(1)或已预约(2)都可以约。
        //    2 也放行是【一单多套餐】的必然要求:第一条明细约成功后订单就是 2,
        //    第二条明细还要接着约。旧实现只认 1,所以一单多套餐时第二条永远约不上。
        //    能不能约最终由「该明细有没有有效预约」决定(下面 ④),不由订单状态决定。
        if (!Integer.valueOf(1).equals(order.getStatus()) && !Integer.valueOf(2).equals(order.getStatus())) {
            throw new BizException("只有已支付的订单可以预约体检");
        }

        // ③ 定位要约的那条明细
        OrderItemEntity item = resolveItem(order, dto.getOrderItemId());

        // ④ 幂等:这条明细已经有有效预约就直接返回那张。
        //    粒度是【明细】而不是订单 —— 订单 9008 的明细 A 约过了,明细 B 仍然要能约。
        //    只算"还有效"的预约,已取消的不算(否则取消后想重新预约会被幂等直接返回已取消的单)。
        AppointmentEntity exist = appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderItemId, item.getId())
                .in(AppointmentEntity::getStatus, AppointmentDuplicateChecker.ACTIVE_STATUS)
                .last("limit 1"));
        if (exist != null) {
            log.info("[预约] 幂等命中 orderItemId={} apptNo={}", item.getId(), exist.getApptNo());
            return toVO(exist, order);
        }

        // ⑤ 体检人(姓名 + 身份证 + 手机号),用于门店核验与防重复预约
        String memberName = dto.getMemberName().trim();
        String phone = dto.getPhone().trim();
        String idCardMask = maskIdCard(dto.getIdCard());

        // ⑥ 解析日期
        LocalDate examDate;
        try {
            examDate = LocalDate.parse(dto.getDate().trim());
        } catch (DateTimeParseException e) {
            throw new BizException("体检日期格式不正确");
        }

        // ⑦ 同一体检人同一天同门店不能重复预约(实名制的业务规则,和改约共用)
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

        // ⑧ 扣号源:先 Redis 原子预扣挡住并发,再由 MySQL 条件更新做最终裁决;
        //    Redis 不可用时本方法内部自动降级为纯库扣减,接口行为不变
        scheduleStockService.deduct(schedule.getId(), 1);

        // ⑨ 生成预约单(实名信息:姓名全文 + 身份证脱敏 + 手机号)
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
        try {
            appointmentMapper.insert(appt);
        } catch (DuplicateKeyException e) {
            // 并发:两个请求同时约同一条明细,都通过了 ④ 的"查不到"(先查后插),
            // 靠 uk_appt_active_order_item(生成列唯一索引)拦下后到的那一个。
            // 回查必须【加锁读】:MySQL 默认 REPEATABLE READ,本事务开头的读已建立一致性快照,
            // 并发事务后提交的那行对普通 SELECT 不可见,回查会返回 null 而误报"请稍后重试"。
            AppointmentEntity winner = findActiveByOrderItemIdForUpdate(item.getId());
            if (winner != null) {
                log.info("[预约] 并发幂等命中 orderItemId={} apptNo={}", item.getId(), winner.getApptNo());
                return toVO(winner, order);
            }
            log.warn("[预约] 唯一索引冲突但回查不到同明细预约 orderItemId={} cause={}",
                    item.getId(), e.getMessage());
            throw new BizException("预约冲突,请稍后重试");
        }

        // ⑩ 订单状态 1→2,用条件更新而不是无条件回写:
        //    无条件 updateById(status=2) 会把"并发的另一次取消/退款"覆盖掉。
        //    已经约过第一条明细的订单本来就是 2,这条 UPDATE 影响 0 行,不影响正确性。
        OrderEntity claim = new OrderEntity();
        claim.setStatus(2);
        orderMapper.update(claim, new LambdaUpdateWrapper<OrderEntity>()
                .eq(OrderEntity::getId, order.getId())
                .eq(OrderEntity::getStatus, 1));

        log.info("[预约] 成功 apptNo={} orderNo={} orderItemId={} member={} date={} slot={}",
                appt.getApptNo(), order.getOrderNo(), item.getId(), memberName, examDate, dto.getTimeSlot());
        return toVO(appt, order);
    }

    /**
     * 定位这次要约的订单明细。
     *
     * <p>传了 orderItemId 就用它(必须属于本订单,否则等于越权约别人的明细);
     * 没传就自动挑「该订单下还没有有效预约的第一条明细」——
     * 单套餐订单因此完全不用改前端,多套餐订单也能逐条约完。
     */
    private OrderItemEntity resolveItem(OrderEntity order, Long orderItemId) {
        List<OrderItemEntity> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItemEntity>()
                .eq(OrderItemEntity::getOrderId, order.getId())
                .orderByAsc(OrderItemEntity::getId));
        if (items.isEmpty()) {
            throw new BizException("订单没有体检项目");
        }

        if (orderItemId != null) {
            return items.stream()
                    .filter(i -> orderItemId.equals(i.getId()))
                    .findFirst()
                    .orElseThrow(() -> new BizException("订单明细不存在或不属于该订单"));
        }

        // 没指定 → 取第一条还没有有效预约的明细
        Set<Long> booked = activeOrderItemIds(order.getId());
        return items.stream()
                .filter(i -> !booked.contains(i.getId()))
                .findFirst()
                .orElseThrow(() -> new BizException("该订单的所有体检项目都已预约,无需重复预约"));
    }

    /** 该订单下已经有有效预约的明细 id 集合 */
    private Set<Long> activeOrderItemIds(Long orderId) {
        return appointmentMapper.selectList(new LambdaQueryWrapper<AppointmentEntity>()
                        .eq(AppointmentEntity::getOrderId, orderId)
                        .in(AppointmentEntity::getStatus, AppointmentDuplicateChecker.ACTIVE_STATUS))
                .stream()
                .map(AppointmentEntity::getOrderItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /**
     * 查这条明细"还有效"的预约(0 待体检 / 1 已完成 / 3 已改约),加锁读。
     *
     * <p>只有并发插入撞唯一索引的分支用得上,且必须加锁:本事务的读视图在方法开头读订单时就固定了
     * (REPEATABLE READ),抢赢的一方是之后才提交的,普通 SELECT 用旧快照看不到它插入的预约单。
     */
    private AppointmentEntity findActiveByOrderItemIdForUpdate(Long orderItemId) {
        return appointmentMapper.selectOne(new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getOrderItemId, orderItemId)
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
     * <p>只留前 3 后 4、中间固定 8 个星号,落库长度恒为 15,不会超 member_id_card_mask VARCHAR(20)。
     * 绝不落明文;也不在这里校验 18 位,护照/港澳台证件同样要能填。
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
