package com.kangjian.cloud.order.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 用户券实例(mkt_coupon_user)—— 只服务于【下单核销】。
 *
 * 为什么放在 order 包:
 *   mkt_coupon_user 在本项目里唯一的写入方就是 OrderCreateService(下单核销券),
 *   商品域的 CouponService 只查券模板(mkt_coupon),不碰这张表。
 *
 * 表结构(V1__init.sql 早就建好了,以前一行代码都没用到,P1-2 的根因):
 *   coupon_id / customer_id / seq_no    uk_coupon_customer_seq(coupon_id,customer_id,seq_no)
 *   status                              0未用 1已用 2过期 3锁定
 *   order_id / used_time                核销时回填,能反查是哪笔订单用的
 *
 * ★ 核销一律用【条件更新 + 看影响行数】,不用"先查再改":
 *   并发下两个请求都能查到 status=0,只有一个 UPDATE 能命中。
 */
public interface CouponUserMapper {

    /**
     * 原子核销一张【该用户未使用】的券。
     *
     * @return 影响行数;0 = 这个用户没有可用的券(没领过 / 已经用掉了)
     */
    @Update("UPDATE mkt_coupon_user "
            + "   SET status = 1, order_id = #{orderId}, used_time = NOW() "
            + " WHERE coupon_id = #{couponId} AND customer_id = #{customerId} AND status = 0 "
            + " LIMIT 1")
    int markUsed(@Param("couponId") Long couponId,
                 @Param("customerId") Long customerId,
                 @Param("orderId") Long orderId);

    /** 这个用户一共领过这张券几张(用来和 mkt_coupon.per_limit 比) */
    @Select("SELECT COUNT(*) FROM mkt_coupon_user "
            + " WHERE coupon_id = #{couponId} AND customer_id = #{customerId}")
    int countOwned(@Param("couponId") Long couponId, @Param("customerId") Long customerId);

    /**
     * 发一张未使用的券给用户(seq_no 由调用方按 countOwned + 1 算)。
     * ★ 撞 uk_coupon_customer_seq 说明并发时同一个 seq 被抢了,直接让异常冒出去,
     *   由全局异常处理器转成"操作太快了,请稍后重试",整个下单事务回滚 —— 券不会被用两次。
     */
    @Insert("INSERT INTO mkt_coupon_user (coupon_id, customer_id, seq_no, status, expire_time, create_time) "
            + "VALUES (#{couponId}, #{customerId}, #{seqNo}, 0, #{expireTime}, NOW())")
    int insertUnused(@Param("couponId") Long couponId,
                     @Param("customerId") Long customerId,
                     @Param("seqNo") int seqNo,
                     @Param("expireTime") java.time.LocalDateTime expireTime);

    /**
     * 发行量扣减:券模板 received + 1,未领完(received &lt; total)才生效。
     *
     * @return 影响行数;0 = 这张券的发行量已经领完了
     */
    @Update("UPDATE mkt_coupon SET received = received + 1 "
            + " WHERE id = #{couponId} AND received < total")
    int claimFromTemplate(@Param("couponId") Long couponId);
}
