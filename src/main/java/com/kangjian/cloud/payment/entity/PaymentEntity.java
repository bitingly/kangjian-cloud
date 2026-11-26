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
    private String payNo;
    // 支付单号 P+时间戳
    private Long orderId;
    private String orderNo;
    private String channel;
    // "ALIPAY" / "MOCK"
    private BigDecimal amount;
    private Integer status;
    // 0待支付 1成功 2已退款
    private String tradeNo;
    // 支付宝交易号(唯一索引)
    private LocalDateTime notifyTime;
    // LocalDateTime
    private String rawNotify;
    // 原始回调报文
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
