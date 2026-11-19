package com.kangjian.cloud.order.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.order.dto.CartAddDTO;
import com.kangjian.cloud.order.entity.CartEntity;
import com.kangjian.cloud.order.mapper.CartMapper;
import com.kangjian.cloud.order.service.CartService;
import com.kangjian.cloud.order.vo.CartVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;

@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
public  class CartController {
    private final CartService cartService;


    @PostMapping("/cart")
    public R<CartVO> addCart(@RequestBody CartAddDTO cartAddDTO) {
        return R.ok(cartService.addCart(cartAddDTO));
    }
    /*@GetMapping("/cart")
    public R<List<CartVO>> getCart(@RequestParam Long OrderId) {
        return null;

    }*/

    /*@GetMapping("/order/{status}")
    public R<List<CartVO>> getOrder(@PathVariable Integer status) {
        System.out.println(status);
        return R.ok(Collections.emptyList());
    }*/
}

