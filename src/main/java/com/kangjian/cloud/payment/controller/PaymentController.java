package com.kangjian.cloud.payment.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.config.PayProperties;
import com.kangjian.cloud.payment.channel.PayResult;
import com.kangjian.cloud.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;

/** C 端支付(发起支付 + 支付宝回调) */
@Slf4j
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-支付")
public class PaymentController {

    private final PaymentService paymentService;
    private final PayProperties payProperties;

    /** 发起支付:mock 直接完成;支付宝返回一段表单,前端提交后跳到收银台 */
    @Operation(summary = "发起支付")
    @PostMapping("/pay/{orderNo}")
    public R<PayResult> pay(@PathVariable String orderNo) {
        return R.ok(paymentService.pay(orderNo));
    }

    /**
     * 支付宝同步跳回(用户付完浏览器回到这里)。
     *
     * ★ 这个接口不在 /api/c 的鉴权范围内(已在 WebMvcConfig 放行)——
     *   支付宝跳转不会带 JWT
     * ★ 参数一律不可信:只拿 out_trade_no 定位支付单,是否成功以主动查单为准
     * ★ 处理完 302 回前端订单页,用户看到的就是最终状态
     */
    @Operation(summary = "支付宝同步回调")
    @GetMapping("/pay/alipay/return")
    public void alipayReturn(@RequestParam Map<String, String> params, HttpServletResponse response) throws IOException {
        String payNo = params.get("out_trade_no");
        String tradeNo = params.get("trade_no");
        log.info("[支付宝] 同步回调 out_trade_no={} trade_no={} trade_status={}",
                payNo, tradeNo, params.get("trade_status"));

        boolean paid = false;
        try {
            paid = paymentService.confirmPaid(payNo, tradeNo);
        } catch (Exception e) {
            log.error("[支付宝] 同步回调处理失败 payNo={}", payNo, e);
        }

        String target = payProperties.getFrontUrl() + (paid ? "?paid=1" : "?paid=0");
        response.sendRedirect(target);
    }
}