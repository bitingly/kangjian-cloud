package com.kangjian.cloud.order.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单快照(oms_order_snapshot)。
 *
 * <p>下单那一刻把订单的"商品 + 门店 + 金额构成 + 规则命中明细"整体序列化存一份 JSON。
 * 为什么要多存一份,而订单明细里已经有套餐名和单价了:
 * <ul>
 *   <li>套餐是可改的(改名、改价、检查组调整),订单明细只留了 name/sub_price 两个字段,
 *       无法证明"当时这个价格是怎么算出来的";</li>
 *   <li>定价规则也是可改的(脚本、优先级、停用),退款对账或客诉时,
 *       没有规则命中记录就倒推不出优惠的来历;</li>
 *   <li>快照只写不改(有唯一索引 uk_snapshot_order_type,一次订单一条),天然是审计凭据。</li>
 * </ul>
 *
 * <p>不继承 BaseEntity:这张表没有 update_time / deleted(快照不允许改),硬套父类会多出两个
 * 每次都要填的字段。create_time 仍然由 MyMetaObjectHandler 填充。
 */
@Data
@TableName("oms_order_snapshot")
public class OrderSnapshotEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    /** 1 整单 / 2 单套餐。当前只写 1 */
    private Integer snapshotType;

    /** JSON 文本:oms_order_snapshot.content 是 JSON 列,MyBatis 按字符串存取 */
    private String content;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
