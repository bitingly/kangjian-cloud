package com.kangjian.cloud.product.coupon.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.product.coupon.service.CouponService;
import com.kangjian.cloud.product.coupon.vo.CouponVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** C 端优惠券(结算页选用) */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-优惠券")
public class CouponController {

    private final CouponService couponService;

    @Operation(summary = "可用优惠券列表")
    @GetMapping("/coupons")
    public R<List<CouponVo>> list() {
        return R.ok(couponService.listAvailable());
    }
}