package com.kangjian.cloud.payment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("oms_payment")
public class PaymentEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 支付单号 P+时间戳 */
    private String payNo;
    private Long orderId;
    private String orderNo;
    /** "ALIPAY" / "MOCK" */
    private String channel;
    private BigDecimal amount;
    /** 0待支付 1成功 2已退款 */
    private Integer status;
    /** 支付宝交易号(唯一索引) */
    private String tradeNo;
    /** 回调时间 */
    private LocalDateTime notifyTime;
    /** 原始回调报文 */
    private String rawNotify;
    /** 渠道确认收款，但该笔支付未应用到订单，需要对账。 */
    private Boolean reconcileRequired;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
