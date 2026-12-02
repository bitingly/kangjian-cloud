package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.ActivityEntity;
import com.kangjian.cloud.admin.mapper.ActivityMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * domain = activity → mkt_activity(营销活动,由 V16 重建)。
 * 前端列:id / name / type / scope / startTime / endTime / status
 *
 * <p>★ 这个域最特殊:前端的 status 是【进行中 / 未开始 / 已结束】,而表里 status 只是启用标志。
 * 所以:
 * <ul>
 *   <li>展示:status=0(停用)→ 已结束;否则按 now 与 start_time / end_time 实时推导;</li>
 *   <li>过滤:三种中文翻译成"时间区间 + status"的组合条件(不能直接 eq status);</li>
 *   <li>写入:进行中 / 未开始 → 1(启用),已结束 → 0(停用)。实际展示仍由时间决定,不会说谎。</li>
 * </ul>
 * 另外 type 直接存中文(V16 把列改成 VARCHAR):前端传的就是这三个中文,
 * 用 tinyint 的 1满减/2折扣/3时段特惠 反而不够一一对应。
 */
@Component
@RequiredArgsConstructor
public class ActivityAdminHandler extends AdminCrudHandler<ActivityEntity> {

    /** 展示状态(V16 起按时间推导,不落库) */
    private static final String RUNNING = "进行中";
    private static final String NOT_STARTED = "未开始";
    private static final String FINISHED = "已结束";

    /** 写入用的映射:只区分"启用 / 停用"(展示状态由 displayStatus 按时间推导) */
    private static final Map<String, Integer> STATUS_WRITE = dict(RUNNING, 1, NOT_STARTED, 1, FINISHED, 0);

    private final ActivityMapper activityMapper;

    @Override
    public String domain() {
        return "activity";
    }

    @Override
    protected String label() {
        return "活动";
    }

    @Override
    protected BaseMapper<ActivityEntity> mapper() {
        return activityMapper;
    }

    @Override
    protected ActivityEntity newEntity() {
        return new ActivityEntity();
    }

    @Override
    protected Long idOf(ActivityEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("name", "scope");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS_WRITE, chinese);
    }

    @Override
    protected void applyDefaults(ActivityEntity entity) {
        entity.setStatus(1);
        entity.setType("限时折扣");
    }

    @Override
    protected Map<String, Object> toVO(ActivityEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("name", entity.getName());
        row.put("type", entity.getType());
        row.put("scope", entity.getScope());
        row.put("startTime", fmt(entity.getStartTime()));
        row.put("endTime", fmt(entity.getEndTime()));
        row.put("status", displayStatus(entity));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, ActivityEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            if (!StringUtils.hasText(name)) {
                throw new BizException("活动名称不能为空");
            }
            entity.setName(name);
        }
        String type = text(dto, "type");
        if (type != null) {
            if (!StringUtils.hasText(type)) {
                throw new BizException("活动类型不能为空");
            }
            entity.setType(type);
        }
        String scope = text(dto, "scope");
        if (scope != null) {
            entity.setScope(scope);
        }
        LocalDateTime startTime = dateTimeOf(dto, "startTime");
        if (startTime != null) {
            entity.setStartTime(startTime);
        }
        LocalDateTime endTime = dateTimeOf(dto, "endTime");
        if (endTime != null) {
            entity.setEndTime(endTime);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // ruleId / storeIds 前端没有列 → 不收
    }

    @Override
    protected void beforeInsert(ActivityEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("活动名称不能为空");
        }
        validatePeriod(entity);
    }

    @Override
    protected void beforeUpdate(ActivityEntity entity, Map<String, Object> dto) {
        validatePeriod(entity);
    }

    @Override
    protected void applyStatusFilter(QueryWrapper<ActivityEntity> wrapper, String chinese) {
        if (!StringUtils.hasText(chinese)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        switch (chinese.trim()) {
            case RUNNING -> wrapper.eq("status", 1).le("start_time", now).ge("end_time", now);
            case NOT_STARTED -> wrapper.eq("status", 1).gt("start_time", now);
            case FINISHED -> wrapper.and(q -> q.eq("status", 0).or().lt("end_time", now));
            default -> throw new BizException("「状态」不支持的值: " + chinese
                    + "(可选: " + RUNNING + " / " + NOT_STARTED + " / " + FINISHED + ")");
        }
    }

    /** 展示状态 = 启用 + 时间区间;停用一律当"已结束" */
    private static String displayStatus(ActivityEntity entity) {
        if (entity.getStatus() != null && entity.getStatus() == 0) {
            return FINISHED;
        }
        LocalDateTime now = LocalDateTime.now();
        if (entity.getStartTime() != null && now.isBefore(entity.getStartTime())) {
            return NOT_STARTED;
        }
        if (entity.getEndTime() != null && now.isAfter(entity.getEndTime())) {
            return FINISHED;
        }
        return RUNNING;
    }

    private static void validatePeriod(ActivityEntity entity) {
        if (entity.getStartTime() == null || entity.getEndTime() == null) {
            throw new BizException("开始时间和结束时间不能为空");
        }
        if (entity.getEndTime().isBefore(entity.getStartTime())) {
            throw new BizException("结束时间不能早于开始时间");
        }
    }
}
