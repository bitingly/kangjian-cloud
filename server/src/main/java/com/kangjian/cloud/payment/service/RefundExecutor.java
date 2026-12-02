package com.kangjian.cloud.payment.service;

import com.kangjian.cloud.order.entity.RefundEntity;
import com.kangjian.cloud.order.mapper.RefundMapper;
import com.kangjian.cloud.payment.channel.PaymentChannel;
import com.kangjian.cloud.payment.channel.RefundContext;
import com.kangjian.cloud.payment.channel.RefundResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

/**
 * 退款执行器(P0-9):把"调渠道退款"这一步从订单取消的事务里抠出来。
 *
 * 为什么必须单独一个 bean:
 *   ★ 事务里调远程接口 = 反模式。支付宝退款是【不可逆】的,钱退回去了,
 *     后面任何 insert/update 抛异常都会把本地记录一起回滚 → 钱退了、系统里查无此事。
 *   ★ 顺序反过来:调用方先在事务 A 里落一条 status=0(处理中)的退款单并提交,
 *     再调这里 doRefund()。远程调用【不在任何事务里】执行。
 *   ★ 失败时用一个小事务把退款单置 2 已驳回;成功/失败的状态推进由调用方的
 *     事务 B 负责(这样"退款单置 3 + 订单置已取消"还在同一个事务里)。
 *
 * 为什么不用 @Transactional 注解:
 *   注解是给"整个方法一个事务"用的,而这里恰恰要求远程调用在事务【外】,
 *   只有写库那一小段才需要事务 —— 所以直接用 TransactionTemplate 把边界画在代码上。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundExecutor {

    private final Map<String, PaymentChannel> channels;
    private final RefundMapper refundMapper;
    private final PlatformTransactionManager transactionManager;

    /**
     * 调渠道退款。**必须在调用方事务提交之后调用**。
     *
     * @return 渠道结果;success=false 时退款单已经被置成 2 已驳回
     */
    public RefundResult doRefund(RefundTask task) {
        if (task == null) {
            return RefundResult.fail("退款任务为空");
        }

        PaymentChannel channel = resolve(task.getChannelCode());
        if (channel == null) {
            String msg = "支付渠道未配置:" + task.getChannelCode();
            log.error("[退款] 渠道未配置,退款单转失败 orderNo={} channel={}", task.getOrderNo(), task.getChannelCode());
            markFailed(task.getRefundId(), msg);
            return RefundResult.fail(msg);
        }

        RefundResult result;
        try {
            // ★ 远程调用:不可逆,且不在事务里
            result = channel.refund(RefundContext.builder()
                    .payNo(task.getPayNo())
                    .refundNo(task.getRefundNo())
                    .amount(task.getAmount())
                    .reason(task.getReason())
                    .build());
        } catch (Exception e) {
            // 渠道抛异常(没配密钥、网络失败……) → 退款单转失败,订单保持已支付,让用户重试
            log.error("[退款] 渠道退款异常 orderNo={} refundNo={}", task.getOrderNo(), task.getRefundNo(), e);
            String msg = StringUtils.hasText(e.getMessage()) ? e.getMessage() : "渠道退款异常";
            markFailed(task.getRefundId(), msg);
            return RefundResult.fail(msg);
        }

        if (result == null || !result.isSuccess()) {
            String msg = result == null || !StringUtils.hasText(result.getFailReason())
                    ? "渠道未受理退款" : result.getFailReason();
            log.warn("[退款] 渠道退款失败 orderNo={} refundNo={} 原因={}", task.getOrderNo(), task.getRefundNo(), msg);
            markFailed(task.getRefundId(), msg);
            return RefundResult.fail(msg);
        }

        log.info("[退款] 渠道退款成功 orderNo={} refundNo={} payNo={} 金额={} 渠道流水={}",
                task.getOrderNo(), task.getRefundNo(), task.getPayNo(), task.getAmount(), result.getTradeNo());
        return result;
    }

    /** 渠道编码 → 实现;支付单里存的是大写,bean 名是小写 */
    private PaymentChannel resolve(String channelCode) {
        if (!StringUtils.hasText(channelCode)) {
            return null;
        }
        return channels.get(channelCode.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * 把退款单置成 2 已驳回(退款失败)。
     *
     * ★ oms_refund.status 只有 0待审核 1已通过 2已驳回 3已退款 —— 没有"失败"这个值,
     *   用 2 语义最接近(渠道拒不退款 / 退款没成),失败原因写进 audit_remark 备查。
     * ★ 单独开事务:这个写入必须活下来,不能跟着后面的业务异常一起回滚。
     */
    private void markFailed(Long refundId, String reason) {
        if (refundId == null) {
            return;
        }
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                RefundEntity update = new RefundEntity();
                update.setId(refundId);
                update.setStatus(2);                       // 2 已驳回 = 退款失败
                update.setAuditTime(LocalDateTime.now());
                update.setAuditRemark(cut(reason, 250));
                refundMapper.updateById(update);
            });
        } catch (Exception e) {
            // 连失败原因都记不下来时,只能靠日志对账
            log.error("[退款] 退款单置失败态也失败了 refundId={} 原因={}", refundId, reason, e);
        }
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
