package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.coupon.entity.CouponEntity;
import com.kangjian.cloud.product.coupon.mapper.CouponMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * domain = coupon → mkt_coupon(优惠券模板)。
 * 前端列:id / name / type / amount / threshold / total / used / startTime / endTime / status
 *
 * <p>used 直接取表里的 received(已领数量),不用再数 mkt_coupon_user:
 * V1 的 mkt_coupon 本来就有 received 列,而且领券时是原子 +1 的,比 count 更准也更快。
 *
 * <p>前端没暴露 discount(折扣率)和 perLimit,所以这里是"只写白名单":
 * 修改时先读库再只覆盖表单字段,discount = 0.90 这类值不会被 null 掉。
 */
@Component
@RequiredArgsConstructor
public class CouponAdminHandler extends AdminCrudHandler<CouponEntity> {

    /** mkt_coupon.type:1 满减 / 2 折扣 */
    private static final Map<String, Integer> TYPE = dict("满减", 1, "折扣", 2);
    private static final Map<Integer, String> TYPE_TEXT = invert(TYPE);
    /** mkt_coupon.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final CouponMapper couponMapper;
    /** 删除前的跨表引用校验 */
    private final AdminReferenceMapper referenceMapper;

    @Override
    public String domain() {
        return "coupon";
    }

    @Override
    protected String label() {
        return "优惠券";
    }

    @Override
    protected BaseMapper<CouponEntity> mapper() {
        return couponMapper;
    }

    @Override
    protected CouponEntity newEntity() {
        return new CouponEntity();
    }

    @Override
    protected Long idOf(CouponEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(CouponEntity entity) {
        entity.setType(1);
        entity.setThreshold(BigDecimal.ZERO);
        entity.setAmount(BigDecimal.ZERO);
        entity.setTotal(0);
        entity.setReceived(0);      // used 的来源
        entity.setPerLimit(1);      // NOT NULL DEFAULT 1,显式给上
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(CouponEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("name", entity.getName());
        row.put("type", labelOf(TYPE_TEXT, entity.getType()));
        row.put("amount", entity.getAmount());
        row.put("threshold", entity.getThreshold());
        row.put("total", entity.getTotal());
        row.put("used", entity.getReceived());
        row.put("startTime", fmt(entity.getStartTime()));
        row.put("endTime", fmt(entity.getEndTime()));
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, CouponEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            if (!StringUtils.hasText(name)) {
                throw new BizException("券名称不能为空");
            }
            entity.setName(name);
        }
        Integer type = codeOf(TYPE, text(dto, "type"), "类型");
        if (type != null) {
            entity.setType(type);
        }
        BigDecimal amount = decimalOf(dto, "amount");
        if (amount != null) {
            entity.setAmount(amount);
        }
        BigDecimal threshold = decimalOf(dto, "threshold");
        if (threshold != null) {
            entity.setThreshold(threshold);
        }
        Integer total = intOf(dto, "total");
        if (total != null) {
            entity.setTotal(total);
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
        // used(received)/discount/perLimit 只读:不收外部传入
    }

    @Override
    protected void beforeInsert(CouponEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("券名称不能为空");
        }
        validatePeriod(entity);
    }

    @Override
    protected void beforeUpdate(CouponEntity entity, Map<String, Object> dto) {
        validatePeriod(entity);
    }

    /**
     * 删除前:券已被领取或已被订单使用就拒绝。
     *
     * <p>券模板和券实例是「模板与实例」的关系,和套餐不同 —— 这里的实例不能级联删:
     * 用户手里那张券是资产,订单上的 {@code coupon_id} 是历史事实,删掉模板会让它们全部指向空。
     * 正确的收尾方式是「停用」(status = 0):停用后不能再领,已领的券仍可按原规则核销。
     */
    @Override
    protected void beforeDelete(CouponEntity entity) {
        long claimed = referenceMapper.countCouponUsersByCoupon(entity.getId());
        if (claimed > 0) {
            throw new BizException("该优惠券已被领取 " + claimed + " 张,不能删除;请改为「停用」");
        }
        long orders = referenceMapper.countOrdersByCoupon(entity.getId());
        if (orders > 0) {
            throw new BizException("该优惠券已被 " + orders + " 笔订单使用,不能删除;请改为「停用」");
        }
    }

    private void validatePeriod(CouponEntity entity) {
        if (entity.getStartTime() == null || entity.getEndTime() == null) {
            throw new BizException("开始时间和结束时间不能为空");
        }
        if (entity.getEndTime().isBefore(entity.getStartTime())) {
            throw new BizException("结束时间不能早于开始时间");
        }
    }
}
