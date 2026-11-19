package com.kangjian.cloud.order.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.order.dto.CartAddDTO;
import com.kangjian.cloud.order.service.CartAddService;
import com.kangjian.cloud.order.service.CartQueryService;
import com.kangjian.cloud.order.vo.CartVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * C 端购物车(需要登录,未在 WebMvcConfig 放行)。
 * 写操作 -> CartAddService;读操作 -> CartQueryService。
 */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-购物车")
public class CartController {

    private final CartAddService cartAddService;
    private final CartQueryService cartQueryService;

    @Operation(summary = "加入购物车(只传 packageId)")
    @PostMapping("/cart")
    public R<CartVO> addCart(@RequestBody CartAddDTO cartAddDTO) {
        return R.ok(cartAddService.addCart(cartAddDTO));
    }

    /** ★ 前端 getCart() 不带任何参数,人从 token 里取,所以这里不能有 @RequestParam */
    @Operation(summary = "我的购物车")
    @GetMapping("/cart")
    public R<List<CartVO>> getCart() {
        return R.ok(cartQueryService.list());
    }
}