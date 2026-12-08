package com.kangjian.cloud.payment.controller;

import com.alipay.api.AlipayApiException;
import com.alipay.api.internal.util.AlipaySignature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kangjian.cloud.common.ratelimit.RateLimit;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.config.PayProperties;
import com.kangjian.cloud.payment.channel.PayResult;
import com.kangjian.cloud.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.math.BigDecimal;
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
    private final ObjectMapper objectMapper;

    /** 发起支付:mock 直接完成;支付宝返回一段表单,前端提交后跳到收银台 */
    @Operation(summary = "发起支付")
    @RateLimit(key = "pay:create", permits = 10, window = 60)
    @PostMapping("/pay/{orderNo}")
    public R<PayResult> pay(@PathVariable String orderNo) {
        return R.ok(paymentService.pay(orderNo));
    }

    /**
     * 支付宝【异步通知】(notify_url,服务器对服务器)。
     *
     * 支付宝是 form-urlencoded POST,所以只能用 @RequestParam Map 接,不能用 @RequestBody
     * 必须验签:notify 是唯一"不经过浏览器"的入账入口,谁都能往这个地址 POST 一段假参数,
     *   不验签 = 谁都能白拿订单;验签用支付宝公钥(PayProperties.Alipay.alipayPublicKey,
     *   和 AlipayPaymentChannel 初始化 AlipayClient 用的是同一个来源)
     * 返回值必须是【纯文本 success】—— 支付宝只认这个字符串,
     *   返回 JSON / 空 / 404 都会让它按 25 次 / 24 小时重试
     * 这个接口在 WebMvcConfig 里已放行(/api/c/pay/alipay/**),不需要 JWT
     */
    @Operation(summary = "支付宝异步通知")
    @PostMapping(value = "/pay/alipay/notify", produces = MediaType.TEXT_PLAIN_VALUE)
    public String alipayNotify(@RequestParam Map<String, String> params) {
        String payNo = params.get("out_trade_no");
        String tradeNo = params.get("trade_no");
        String tradeStatus = params.get("trade_status");
        // 支付宝回调里带的【实收金额】,一起交给 confirmPaid 做金额核对
        String totalAmount = params.get("total_amount");
        log.info("[支付宝] 异步通知 out_trade_no={} trade_no={} trade_status={} total_amount={}",
                payNo, tradeNo, tradeStatus, totalAmount);

        // ① 验签:不过就 failure,一行业务都不许走
        if (!verifyAlipaySign(params)) {
            log.warn("[支付宝] 异步通知验签失败,已拒绝 out_trade_no={}", payNo);
            return "failure";
        }

        // ② 只处理成功态;其它状态(WAIT_BUYER_PAY / TRADE_CLOSED)回 success 让支付宝别再重试
        boolean successStatus = "TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus);
        if (!successStatus) {
            log.info("[支付宝] 异步通知非成功态,忽略 out_trade_no={} trade_status={}", payNo, tradeStatus);
            return "success";
        }

        // ③ 入账(内部幂等;主动查单以支付宝服务端答复为准)
        try {
            // 回调的 total_amount 也传进去:null(没带/解析不了)就跳过这一层校验,不阻塞入账
            // 原始报文整表序列化后一起落库(oms_payment.raw_notify),用于事后对账 / 客诉举证 / 异常重放
            boolean paid = paymentService.confirmPaid(payNo, tradeNo, parseAmount(totalAmount), toJson(params));
            if (!paid) {
                // 钱可能还没到账/查单失败 → 回 failure,让支付宝按策略重试,别把订单丢了
                log.warn("[支付宝] 异步通知未能确认支付,等待支付宝重试 out_trade_no={}", payNo);
                return "failure";
            }
            return "success";
        } catch (Exception e) {
            log.error("[支付宝] 异步通知入账失败 out_trade_no={}", payNo, e);
            return "failure";
        }
    }

    /**
     * 把回调参数整表序列化成 JSON,交给 PaymentService 落 oms_payment.raw_notify。
     *
     * <p>为什么在验签【通过之后】才调用:验签失败意味着对方可能根本不是支付宝 ——
     * 任何人都能往这个地址 POST 一段假参数。无条件落库等于对外开放一个免费写库入口,
     * 几万条假请求就能把 raw_notify 撑满。失败请求只留 warn 日志,足够排查。
     *
     * <p>序列化失败不能影响入账:报文是佐证材料,拿不到就返回 null,让支付照常确认。
     */
    private String toJson(Map<String, String> params) {
        try {
            return objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            log.warn("[支付宝] 回调报文序列化失败,不影响入账 out_trade_no={}",
                    params.get("out_trade_no"), e);
            return null;
        }
    }

    /**
     * 用支付宝公钥验签(RSA2)。
     * 公钥从 PayProperties.Alipay 取 —— 和 AlipayPaymentChannel 构造 AlipayClient 同源
     */
    private boolean verifyAlipaySign(Map<String, String> params) {
        PayProperties.Alipay cfg = payProperties.getAlipay();
        if (cfg == null || !StringUtils.hasText(cfg.getAlipayPublicKey())) {
            log.warn("[支付宝] 异步通知验签失败:未配置 kj.pay.alipay.alipay-public-key");
            return false;
        }
        String charset = StringUtils.hasText(cfg.getCharset()) ? cfg.getCharset() : "UTF-8";
        String signType = StringUtils.hasText(cfg.getSignType()) ? cfg.getSignType() : "RSA2";
        if (!StringUtils.hasText(params.get("sign"))) {
            log.warn("[支付宝] 异步通知缺少 sign 参数 out_trade_no={}", params.get("out_trade_no"));
            return false;
        }
        try {
            return AlipaySignature.rsaCheckV1(params, cfg.getAlipayPublicKey(), charset, signType);
        } catch (AlipayApiException e) {
            log.warn("[支付宝] 异步通知验签异常 out_trade_no={}", params.get("out_trade_no"), e);
            return false;
        }
    }

    /**
     * 把支付宝回调里的金额字符串转成 BigDecimal。
     * 解析不了就返回 null(交给 confirmPaid 跳过"回调金额"这一层校验),
     *   绝不因为回调金额格式怪就把一笔真付了钱的订单卡成待支付。
     */
    private BigDecimal parseAmount(String amount) {
        if (!StringUtils.hasText(amount)) {
            return null;
        }
        try {
            return new BigDecimal(amount.trim());
        } catch (NumberFormatException e) {
            log.warn("[支付宝] 回调金额不是合法数字,跳过该层校验 total_amount={}", amount);
            return null;
        }
    }

    /**
     * 支付宝同步跳回(用户付完浏览器回到这里)。
     *
     * 这个接口不在 /api/c 的鉴权范围内(已在 WebMvcConfig 放行)——
     *   支付宝跳转不会带 JWT
     * 参数一律不可信:只拿 out_trade_no 定位支付单,是否成功以主动查单为准
     * 处理完 302 回前端订单页,用户看到的就是最终状态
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
