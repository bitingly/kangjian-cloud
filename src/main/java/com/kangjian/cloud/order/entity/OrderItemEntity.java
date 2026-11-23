package com.kangjian.cloud.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单明细(oms_order_item)。
 *
 * ★ 不继承 BaseEntity —— 这张表没有 deleted 列,继承会报 Unknown column 'deleted'
 * ★ package_name 和 sub_price 是【快照】:
 *   下单那一刻的套餐名和单价,套餐日后改名/调价都不影响历史订单
 */
@Data
@TableName("oms_order_item")
public class OrderItemEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属订单 */
    private Long orderId;

    /** 套餐 id(引用用) */
    private Long packageId;

    /** 快照:下单时的套餐名 */
    private String packageName;

    /** 门店(与订单保持一致) */
    private Long storeId;

    /** 快照:下单时的单价 */
    private BigDecimal subPrice;

    /** 数量 */
    private Integer quantity;

    /** 小计 = subPrice × quantity */
    private BigDecimal amount;

    /** 数据库有 DEFAULT CURRENT_TIMESTAMP;插入时可以不填 */
    private LocalDateTime createTime;
}