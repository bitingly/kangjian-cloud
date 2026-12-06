package com.kangjian.cloud.appointment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.List;

/**
 * "同一体检人、同一天、同一家门店不能有两张有效预约" —— 约号和改约共用的业务规则。
 *
 * 抽出来的原因：改约原来完全没校验(把 B 从高新店改到中心店,
 *   就会出现张三同一天在中心店有两张有效预约 —— 两条号被同一个人占着。
 *
 * 哪些状态算"有效":
 *     0 待体检 / 1 已完成 / 3 已改约 —— 都还占着那天的号,所以都算;
 *     2 已取消 不算(取消了号源已经还回去了)。
 *   特别注意 3:改约后本单状态就是 3,如果不算 3,
 *   用户就能在改约成功后再约一张同店同日的单子,重复校验形同虚设。
 */
@Component
@RequiredArgsConstructor
public class AppointmentDuplicateChecker {

    /** 占用号源的状态:待体检 / 已完成 / 已改约 */
    public static final List<Integer> ACTIVE_STATUS = List.of(0, 1, 3);

    private final AppointmentMapper appointmentMapper;

    /**
     * 校验"同一体检人同一天同一门店"是否已有有效预约,有则抛业务异常。
     * <p>
     * 已知局限:
     * 1. 查重与 INSERT 之间没有锁,并发下可能都查不到重复,造成重复占号。
     *    后果可控(多占一个号,人工取消即还号),因此不引入分布式锁。
     *    注意范围:这条局限只存在于【跨订单】的"同一个人约两单";
     *    同一订单的并发重复提交由 AppointmentCreateService 的"订单 1→2 条件更新"挡住,不会重复占号。
     * 2. 不用库级唯一索引:唯一键只能建在姓名/手机号上,而这两者不等于"同一个人"
     *    (代家人预约、一个手机号约多人是正常业务),建了会误杀。
     *
     * @param excludeAppointmentId 改约时传自己的 id(自己不算重复);约号时传 null
     */
    public void assertNoDuplicate(Long storeId, LocalDate examDate, String memberName,
                                  String memberPhone, Long excludeAppointmentId) {
        if (storeId == null || examDate == null || !StringUtils.hasText(memberName)) {
            // 关键字段缺失时不做判断(宁可放过,也不要误杀正常预约)
            return;
        }
        LambdaQueryWrapper<AppointmentEntity> wrapper = new LambdaQueryWrapper<AppointmentEntity>()
                .eq(AppointmentEntity::getStoreId, storeId)
                .eq(AppointmentEntity::getExamDate, examDate)
                .eq(AppointmentEntity::getMemberName, memberName.trim())
                .in(AppointmentEntity::getStatus, ACTIVE_STATUS);
        // 手机号是老的核验字段,历史数据可能为空:为空就不作为条件,免得 `phone = null` 恒不命中
        if (StringUtils.hasText(memberPhone)) {
            wrapper.eq(AppointmentEntity::getMemberPhone, memberPhone.trim());
        }
        if (excludeAppointmentId != null) {
            wrapper.ne(AppointmentEntity::getId, excludeAppointmentId);
        }
        Long dup = appointmentMapper.selectCount(wrapper);
        if (dup != null && dup > 0) {
            throw new BizException("该体检人当天在这家门店已有预约,请勿重复预约");
        }
    }
}
