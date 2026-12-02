package com.kangjian.cloud.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单(oms_order)。
 *
 * ★ 继承 BaseEntity:create_time / update_time / deleted 都在父类里
 *   (deleted 有 @TableLogic,所以订单是【逻辑删除】—— 交易凭证不能物理删)
 * ★ id 必须自己声明 —— BaseEntity 里没有 id
 * ★ idempotent_key 上有唯一索引 uk_order_customer_idem(customer_id, idempotent_key),
 *   是防重复下单的最后一道关;带上 customer_id 是为了不让不同用户互相撞键/串单(P1-1)
 */
@Data
@TableName("oms_order")
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 订单号,如 KJ20261124000001(唯一索引 uk_order_no) */
    private String orderNo;

    /** 下单用户 */
    private Long customerId;

    /** 体检门店 */
    private Long storeId;

    /** 原价合计 */
    private BigDecimal totalAmount;

    /** 优惠合计 */
    private BigDecimal discountAmount;

    /** 应付金额 = totalAmount - discountAmount */
    private BigDecimal payAmount;

    /** 使用的优惠券(可空) */
    private Long couponId;

    /**
     * 0待支付 1已支付待约号 2已预约待体检 3已完成 4已取消。
     * ★ DDL 注释里还有 "5退款中",但全项目没有任何地方写入 5 ——
     *   退款过程的状态记在 oms_refund.status(0 处理中 / 2 失败 / 3 已退款),
     *   订单在退款成功后直接落到 4 已取消。别按 5 写过任何判断。
     */
    private Integer status;

    /** 0待支付 1支付成功 2已退款 */
    private Integer payStatus;

    /** 支付渠道:mock / alipay / wx */
    private String payChannel;

    /** 支付平台交易号 */
    private String tradeNo;

    /** 支付时间 */
    private LocalDateTime payTime;

    /** 支付超时时间(下单时设为 now+30 分钟) */
    private LocalDateTime expireTime;

    /** 取消原因 */
    private String cancelReason;

    /** 备注 */
    private String remark;

    /** 幂等键(前端进入结算页生成一次,重复提交时复用) */
    private String idempotentKey;
}