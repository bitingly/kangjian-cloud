package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.appointment.service.AppointmentCreateService;
import com.kangjian.cloud.checkin.entity.CheckinEntity;
import com.kangjian.cloud.checkin.mapper.CheckinMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * domain = checkin → app_appointment(只读)。
 * 主表用预约单而不是签到表:页面要同时展示"待签到"和"已签到",
 * 是否签到由 toVO 查 app_checkin 决定。
 */
@Component
@RequiredArgsConstructor
public class AdminCheckinHandler extends AdminCrudHandler<AppointmentEntity> {

    private final AppointmentMapper appointmentMapper;
    private final CheckinMapper checkinMapper;
    private final PackageMapper packageMapper;

    @Override
    public String domain() {
        return "checkin";
    }

    @Override
    protected String label() {
        return "签到";
    }

    @Override
    protected BaseMapper<AppointmentEntity> mapper() {
        return appointmentMapper;
    }

    @Override
    protected AppointmentEntity newEntity() {
        return new AppointmentEntity();
    }

    @Override
    protected Long idOf(AppointmentEntity entity) {
        return entity.getId();
    }

    @Override
    protected Map<String, Object> toVO(AppointmentEntity a) {
        CheckinEntity c = checkinMapper.selectOne(new LambdaQueryWrapper<CheckinEntity>()
                .eq(CheckinEntity::getAppointmentId, a.getId())
                .last("limit 1"));
        PackageEntity p = packageMapper.selectById(a.getPackageId());

        Map<String, Object> m = row();
        m.put("id", a.getId());
        m.put("customerName", a.getMemberName());
        m.put("phone", a.getMemberPhone());
        m.put("packageName", p == null ? "" : p.getName());
        m.put("checkinCode", AppointmentCreateService.checkinCode(a.getApptNo()));
        m.put("queueNo", c == null ? "" : c.getQueueNo());
        m.put("checkinTime", c == null || c.getCheckinTime() == null ? "" : c.getCheckinTime());
        m.put("status", c == null ? "待签到" : "已签到");
        return m;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, AppointmentEntity entity) {
        // 只读,不接收表单写入
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("appt_no", "member_name", "member_phone");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return null;
    }

    @Override
    protected boolean readonly() {
        return true;
    }

    @Override
    protected void applyFilter(QueryWrapper<AppointmentEntity> wrapper) {
        wrapper.eq("exam_date", LocalDate.now()).in("status", 0, 3);
    }

    @Override
    protected void applyOrder(QueryWrapper<AppointmentEntity> wrapper) {
        wrapper.orderByAsc("time_slot").orderByAsc("id");
    }
}
