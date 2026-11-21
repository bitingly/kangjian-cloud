package com.kangjian.cloud.order.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.order.dto.CartAddDTO;
import com.kangjian.cloud.order.dto.CartUpdateDTO;
import com.kangjian.cloud.order.service.CartAddService;
import com.kangjian.cloud.order.service.CartDeleteService;
import com.kangjian.cloud.order.service.CartQueryService;
import com.kangjian.cloud.order.service.CartUpdateService;
import com.kangjian.cloud.order.vo.CartVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * C 端购物车(需要登录,未在 WebMvcConfig 放行)。
 * 按操作拆 Service:加购 / 查询 / 修改 / 删除 各一个。
 *
 * ★ 路径必须和前端 src/api/cart.js 对齐:
 *   GET    /api/c/cart              我的购物车
 *   POST   /api/c/cart              加购      body {packageId}
 *   PUT    /api/c/cart/{id}         改数量/勾选 body {quantity} 或 {selected}
 *   DELETE /api/c/cart/{id}         删除
 */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-购物车")
public class CartController {

    private final CartAddService cartAddService;
    private final CartQueryService cartQueryService;
    private final CartUpdateService cartUpdateService;
    private final CartDeleteService cartDeleteService;

    @Operation(summary = "加入购物车(只传 packageId)")
    @PostMapping("/cart")
    public R<CartVO> addCart(@Valid @RequestBody CartAddDTO cartAddDTO) {
        return R.ok(cartAddService.addCart(cartAddDTO));
    }

    /** 前端 getCart() 不带任何参数,人从 token 里取,所以这里不能有 @RequestParam */
    @Operation(summary = "我的购物车")
    @GetMapping("/cart")
    public R<List<CartVO>> getCart() {
        return R.ok(cartQueryService.list());
    }

    /** 改数量 / 改勾选(前端 updateCartItem(id, {quantity}) 或 {selected}) */
    @Operation(summary = "修改购物车项(数量/勾选)")
    @PutMapping("/cart/{id}")
    public R<Void> updateCart(@PathVariable Long id, @Valid @RequestBody CartUpdateDTO dto) {
        cartUpdateService.update(id, dto);
        return R.ok();
    }

    /** 删除一项(前端 removeCartItem(id) -> DELETE /c/cart/{id}) */
    @Operation(summary = "删除购物车项")
    @DeleteMapping("/cart/{id}")
    public R<Void> deleteCart(@PathVariable Long id) {
        cartDeleteService.remove(id);
        return R.ok();
    }
}