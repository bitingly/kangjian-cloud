package com.kangjian.cloud.payment.channel;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.config.PayProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 支付宝渠道(电脑网站支付 alipay.trade.page.pay)。
 *
 * ★ @Component("alipay") 的名字必须和 PayProperties.channel 配的值一致
 *   PaymentService 里 channels.get(properties.getChannel()) 靠这个 key 取实现
 *
 * ★ AlipayClient 懒加载:没有配置密钥时(比如本地用 mock 渠道),
 *   启动不应该因为支付宝配置为空而失败 —— 只有真正调用时才报"未配置"
 */
@Slf4j
@Component("alipay")
@RequiredArgsConstructor
public class AlipayPaymentChannel implements PaymentChannel {

    private final PayProperties properties;

    /** 懒加载 + 双重检查(DCL);volatile 保证可见性 */
    private volatile AlipayClient client;

    @Override
    public String code() {
        return "alipay";
    }

    @Override
    public PayResult prepay(PayContext ctx) {
        AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
        request.setReturnUrl(properties.getAlipay().getReturnUrl());
        request.setNotifyUrl(properties.getAlipay().getNotifyUrl());
        request.setBizContent(bizContent(ctx));
        try {
            // pageExecute 返回的是一段自动提交的 <form>,前端写进页面浏览器就会 POST 到支付宝
            String form = client().pageExecute(request).getBody();
            log.info("[支付宝] 生成支付表单 payNo={} amount={}", ctx.getPayNo(), ctx.getAmount());
            return PayResult.form(form);
        } catch (AlipayApiException e) {
            log.error("[支付宝] 下单失败 payNo={}", ctx.getPayNo(), e);
            throw new BizException("发起支付失败,请稍后重试");
        }
    }

    @Override
    public boolean queryPaid(String payNo) {
        // TRADE_SUCCESS = 交易成功;TRADE_FINISHED = 交易结束(不可退款)
        return isPaidStatus(queryTrade(payNo).getTradeStatus());
    }

    /**
     * 查渠道【实收金额】(P1-19):复用同一个 alipay.trade.query,
     * 只有"查询成功且已支付"才返回 total_amount 解析出来的金额。
     *
     * ★ 未支付 / 没有 total_amount / 解析失败 → 返回 null(交回调用方跳过这一层比对),
     *   绝不因为"拿不到金额"就把一笔已确认的支付卡住。
     */
    @Override
    public BigDecimal queryPaidAmount(String payNo) {
        AlipayTradeQueryResponse response = queryTrade(payNo);
        String status = response.getTradeStatus();
        if (!isPaidStatus(status)) {
            log.info("[支付宝] 查实收金额:交易未成功 payNo={} tradeStatus={}", payNo, status);
            return null;
        }
        String totalAmount = response.getTotalAmount();
        if (!StringUtils.hasText(totalAmount)) {
            log.warn("[支付宝] 查单成功但没有 total_amount,跳过实收金额比对 payNo={}", payNo);
            return null;
        }
        try {
            return new BigDecimal(totalAmount.trim());
        } catch (NumberFormatException e) {
            log.warn("[支付宝] total_amount 不是合法金额,跳过实收金额比对 payNo={} total_amount={}",
                    payNo, totalAmount);
            return null;
        }
    }

    /** 调 alipay.trade.query 查单(queryPaid / queryPaidAmount 共用);网络/签名异常一律抛业务异常 */
    private AlipayTradeQueryResponse queryTrade(String payNo) {
        AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
        request.setBizContent("{\"out_trade_no\":\"" + escape(payNo) + "\"}");
        try {
            AlipayTradeQueryResponse response = client().execute(request);
            log.info("[支付宝] 查单 payNo={} tradeStatus={}", payNo, response.getTradeStatus());
            return response;
        } catch (AlipayApiException e) {
            log.error("[支付宝] 查单失败 payNo={}", payNo, e);
            throw new BizException("查询支付结果失败,请稍后重试");
        }
    }

    /** TRADE_SUCCESS = 交易成功;TRADE_FINISHED = 交易结束(不可退款) */
    private static boolean isPaidStatus(String status) {
        return "TRADE_SUCCESS".equals(status) || "TRADE_FINISHED".equals(status);
    }

    /** 业务参数:out_trade_no 用支付单号(不能用订单号,重试会撞单) */
    private String bizContent(PayContext ctx) {
        return "{"
                + "\"out_trade_no\":\"" + escape(ctx.getPayNo()) + "\","
                + "\"total_amount\":\"" + ctx.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString() + "\","
                + "\"subject\":\"" + escape(ctx.getSubject()) + "\","
                + "\"product_code\":\"FAST_INSTANT_TRADE_PAY\""
                + "}";
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** 懒加载客户端;没配密钥就明确报"未配置",而不是让整个应用启动失败 */
    private AlipayClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    PayProperties.Alipay cfg = properties.getAlipay();
                    if (!StringUtils.hasText(cfg.getAppId())
                            || !StringUtils.hasText(cfg.getPrivateKey())
                            || !StringUtils.hasText(cfg.getAlipayPublicKey())) {
                        throw new BizException("支付宝支付未配置,请联系管理员");
                    }
                    client = new DefaultAlipayClient(
                            cfg.getGatewayUrl(), cfg.getAppId(), cfg.getPrivateKey(),
                            "json", cfg.getCharset(), cfg.getAlipayPublicKey(), cfg.getSignType());
                    log.info("[支付宝] 客户端初始化完成 appId={} gateway={}", cfg.getAppId(), cfg.getGatewayUrl());
                }
            }
        }
        return client;
    }

    @Override
    public RefundResult refund(RefundContext ctx) {
        AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
        // out_request_no = 退款请求号 = 幂等键,重复提交不会重复退钱
        request.setBizContent("{"
                + "\"out_trade_no\":\"" + escape(ctx.getPayNo()) + "\","
                + "\"refund_amount\":\"" + ctx.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString() + "\","
                + "\"out_request_no\":\"" + escape(ctx.getRefundNo()) + "\","
                + "\"refund_reason\":\"" + escape(ctx.getReason()) + "\""
                + "}");
        try {
            AlipayTradeRefundResponse response = client().execute(request);
            if (!response.isSuccess()) {
                log.warn("[支付宝] 退款失败 refundNo={} code={} msg={}",
                        ctx.getRefundNo(), response.getSubCode(), response.getSubMsg());
                return RefundResult.fail(response.getSubMsg());
            }
            log.info("[支付宝] 退款成功 refundNo={} tradeNo={} amount={}",
                    ctx.getRefundNo(), response.getTradeNo(), ctx.getAmount());
            return RefundResult.ok(response.getTradeNo());
        } catch (AlipayApiException e) {
            log.error("[支付宝] 退款异常 refundNo={}", ctx.getRefundNo(), e);
            return RefundResult.fail(e.getMessage());
        }
    }
}