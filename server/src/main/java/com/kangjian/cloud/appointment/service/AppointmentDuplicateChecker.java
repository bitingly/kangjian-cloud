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
 * ★ 为什么抽出来:改约原来完全没校验(见 P1-7),把 B 从高新店改到中心店,
 *   就会出现张三同一天在中心店有两张有效预约 —— 两条号被同一个人占着。
 *
 * ★ 哪些状态算"有效":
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
     *
     * ★★ 已知局限(P1-7,这里只写清楚取舍,不做功能改动):
     *
     *   1) 【查重与插入之间存在并发窗口】
     *      本方法只做 SELECT 查重,真正的 INSERT 在调用方(AppointmentCreateService / 改约)之后才执行,
     *      两者之间没有任何锁。两个请求几乎同时进来时,可能【都查不到重复】→ 都插成功 →
     *      同一个体检人当天同一家门店出现两张有效预约。这不是"忘了加锁",而是下面第 2 条的必然结果。
     *
     *   2) 【为什么不用库级唯一索引把它堵死】
     *      唯一索引只能建在真实列上,即"姓名 + 手机 + 日期 + 门店"(或其中一部分)。
     *      但"同名 / 同手机号"绝不等于"同一个人":一个手机号给全家人(老人、小孩)约号、
     *      代人预约都是正常业务。真建了唯一索引,这些【正常的家庭成员/代人预约】会被直接拒掉(误杀),
     *      而且是要靠改库结构才能修复的生产事故。
     *
     *   3) 【本项目的取舍】
     *      两害相权取其轻:接受极小概率的"重复占号",换取不误杀正常业务。
     *      重复占号的后果是可控的 —— 号源多占一个,门店/客服可以人工取消(取消会还号),
     *      不会产生错账、不会丢数据;而误杀是用户当场约不上,且无法自助恢复。
     *      真要做到强一致,正确做法是在"DAL 层加分布式锁 / 数据库唯一键带 member_id"这种
     *      能区分"人"的维度上做,而不是拿姓名+手机号当人的身份 —— 那是业务模型变更,不在本次范围。
     *
     * @param excludeAppointmentId 改约时传自己的 id(自己不能算重复);约号时传 null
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
        // ★ 手机号是老的核验字段,历史数据可能为空:为空就不作为条件,免得 `phone = null` 恒不命中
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
