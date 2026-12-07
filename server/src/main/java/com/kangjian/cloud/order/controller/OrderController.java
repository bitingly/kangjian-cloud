package com.kangjian.cloud.order.controller;

import com.kangjian.cloud.common.ratelimit.RateLimit;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.order.dto.OrderCancelDTO;
import com.kangjian.cloud.order.dto.OrderCreateDTO;
import com.kangjian.cloud.order.service.OrderCancelService;
import com.kangjian.cloud.order.service.OrderCreateService;
import com.kangjian.cloud.order.service.OrderQueryService;
import com.kangjian.cloud.order.vo.OrderDetailVO;
import com.kangjian.cloud.order.vo.OrderListVO;
import com.kangjian.cloud.order.vo.OrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** C 端订单(需要登录) */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-订单")
public class OrderController {

    private final OrderCreateService orderCreateService;
    private final OrderCancelService orderCancelService;
    private final OrderQueryService orderQueryService;

    /** 提交订单:按购物车勾选项生成,商品和金额都由后端决定 */
    @Operation(summary = "提交订单")
    @RateLimit(key = "order:create", permits = 5, window = 60)
    @PostMapping("/orders")
    public R<OrderVO> create(@Valid @RequestBody OrderCreateDTO dto) {
        return R.ok(orderCreateService.createOrder(dto));
    }

    /**
     * 我的订单列表(可按状态过滤,status 传中文或数字都行)。
     * page/pageSize 都可选:都不传 = 一次返回全部(和以前一样);
     *   都传 = 真分页,total 是数据库 count 出来的总数。
     */
    @Operation(summary = "我的订单")
    @GetMapping("/orders")
    public R<RPage<OrderListVO>> list(@RequestParam(required = false) String status,
                                      @RequestParam(required = false) Integer page,
                                      @RequestParam(required = false) Integer pageSize) {
        return R.ok(orderQueryService.list(status, page, pageSize));
    }

    /** 订单详情(含明细) */
    @Operation(summary = "订单详情")
    @GetMapping("/orders/{orderNo}")
    public R<OrderDetailVO> detail(@PathVariable String orderNo) {
        return R.ok(orderQueryService.detail(orderNo));
    }

    /** 取消订单(已支付的会标成已退款;已预约的会同步取消预约并还号) */
    @Operation(summary = "取消订单")
    @PostMapping("/orders/{orderNo}/cancel")
    public R<Void> cancel(@PathVariable String orderNo,
                          @RequestBody(required = false) OrderCancelDTO dto) {
        orderCancelService.cancel(orderNo, dto == null ? null : dto.getReason());
        return R.ok();
    }
}
