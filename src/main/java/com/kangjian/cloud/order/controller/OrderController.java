package com.kangjian.cloud.order.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.order.dto.OrderCreateDTO;
import com.kangjian.cloud.order.service.OrderCreateService;
import com.kangjian.cloud.order.vo.OrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** C 端订单(需要登录) */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-订单")
public class OrderController {

    private final OrderCreateService orderCreateService;

    /** 提交订单:按购物车勾选项生成,商品和金额都由后端决定 */
    @Operation(summary = "提交订单")
    @PostMapping("/orders")
    public R<OrderVO> create(@Valid @RequestBody OrderCreateDTO dto) {
        return R.ok(orderCreateService.createOrder(dto));
    }
}