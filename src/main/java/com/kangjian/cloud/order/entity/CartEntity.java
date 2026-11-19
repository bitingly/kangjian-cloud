package com.kangjian.cloud.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * 购物车(oms_cart)。
 *
 * 1) @TableName 是 oms_cart —— 不是 oms_order_item(那张是订单明细,归属维度是 order_id)
 * 2) 不继承 BaseEntity —— oms_cart 没有 deleted 列,
 *    继承后 MyBatis-Plus 的 @TableLogic 会给所有 SQL 自动加 "AND deleted = 0" → Unknown column
 * 3) 购物车用【物理删除】—— 临时数据;逻辑删除会让 deleted=1 的行继续占着唯一索引
 *    uk_cart_customer_pkg_store,导致"删了再加购"撞索引且查不到
 * 4) 归属维度是 customer_id,和订单没有任何关系(所以没有 orderId)
 * 5) createTime / updateTime 只读:由数据库 DEFAULT CURRENT_TIMESTAMP 填,
 *    Java 侧 insert 时留 null,MyBatis-Plus 会跳过该字段(默认 NOT_NULL 策略)
 */
@Data
@TableName("oms_cart")
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CartEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 谁的购物车 —— 只能从 token 取,绝不信前端 */
    private Long customerId;

    private Long packageId;

    /** 0 = 待定门店(加购时还没选,下单时再选) */
    private Long storeId;

    private Integer quantity;

    /** 1 勾选 / 0 未勾选(前端字段名叫 selected,由 VO 转成 boolean) */
    private Integer checked;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}