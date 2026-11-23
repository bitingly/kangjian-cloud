package com.kangjian.cloud.product.coupon.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.product.coupon.entity.CouponEntity;
import com.kangjian.cloud.product.coupon.mapper.CouponMapper;
import com.kangjian.cloud.product.coupon.vo.CouponVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

/** 优惠券查询(结算页可选用券)。 */
@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponMapper couponMapper;

    /**
     * 当前可用的满减券。
     *
     * 条件:
     *   status = 1                券在启用
     *   type   = 1                ★ 第一版只支持满减券;折扣券(type=2)前端还没有展示逻辑,
     *                             返回了会显示成 "满 800 减 0" -> 先过滤掉
     *   start_time <= now <= end_time   在有效期内
     *   received < total          还没领完
     * 排序:满减金额从大到小(用户更关心大额券)
     */
    public List<CouponVo> listAvailable() {
        LocalDateTime now = LocalDateTime.now();

        List<CouponEntity> list = couponMapper.selectList(new LambdaQueryWrapper<CouponEntity>()
                .eq(CouponEntity::getStatus, 1)
                .eq(CouponEntity::getType, 1)
                .le(CouponEntity::getStartTime, now)
                .ge(CouponEntity::getEndTime, now)
                .apply("received < total")          // 列与列比较,Wrappers 的 lt 只能比常量,所以用 apply
                .orderByDesc(CouponEntity::getAmount));

        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        return list.stream().map(CouponService::toVo).toList();
    }

    private static CouponVo toVo(CouponEntity e) {
        if (e == null) {
            return null;
        }
        return CouponVo.builder()
                .id(e.getId())
                .name(e.getName())
                .type(e.getType())
                .threshold(e.getThreshold())
                .amount(e.getAmount())
                .discount(e.getDiscount())
                .build();
    }
}