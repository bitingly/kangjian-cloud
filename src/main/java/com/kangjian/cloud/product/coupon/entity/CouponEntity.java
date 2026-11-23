package com.kangjian.cloud.product.coupon.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 优惠券模板(mkt_coupon)。
 * ★ 不继承 BaseEntity —— 这张表没有 deleted 列(逻辑删除字段),
 *   继承后 MyBatis-Plus 会自动给 SQL 加 "AND deleted = 0" -> Unknown column
 * ★ 这张表是【券模板】(领了多少人、每人限几张),用户领到的券在 mkt_coupon_user
 */
@Data
@TableName("mkt_coupon")
public class CouponEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    /** 1 满减 / 2 折扣 */
    private Integer type;

    /** 使用门槛(满多少可用) */
    private BigDecimal threshold;

    /** 满减金额(type=1 时有效) */
    private BigDecimal amount;

    /** 折扣(type=2 时有效,如 0.90) */
    private BigDecimal discount;

    /** 发行量 */
    private Integer total;

    /** 已领数量 */
    private Integer received;

    /** 每人限领 */
    private Integer perLimit;

    /** 有效期开始 */
    private LocalDateTime startTime;

    /** 有效期结束 */
    private LocalDateTime endTime;

    /** 1 启用 / 0 停用 */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}