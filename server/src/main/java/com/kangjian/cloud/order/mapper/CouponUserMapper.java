package com.kangjian.cloud.order.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 用户券实例(mkt_coupon_user),只服务于下单核销。
 *
 * <p>放在 order 包:唯一写入方是 OrderCreateService,商品域的 CouponService
 * 只查券模板(mkt_coupon),不碰这张表。
 *
 * <p>status:0 未用 / 1 已用 / 2 过期 / 3 锁定。
 * 核销一律用条件更新并检查影响行数,不用"先查再改":并发下只有一个 UPDATE 能命中。
 */
public interface CouponUserMapper {

    /**
     * 原子核销一张该用户未使用的券。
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
     * 取消订单 / 退款成功时,把这笔订单核销掉的券还回去(1 已用 → 0 未用)。
     *
     * <p>条件里三样缺一不可:order_id 限定只还这一笔订单用掉的券;
     * status = 1 只还"已使用"的,已过期 / 锁定不动;SET 里清空 order_id 与 used_time。
     * 幂等:执行完这些行就是 status=0,再执行命中 0 行,取消重试不会多还。
     *
     * @return 影响行数;0 = 这笔订单没用过券(或已经还过了)
     */
    @Update("UPDATE mkt_coupon_user "
            + "   SET status = 0, order_id = NULL, used_time = NULL "
            + " WHERE order_id = #{orderId} AND status = 1")
    int releaseByOrder(@Param("orderId") Long orderId);

    /**
     * 发一张未使用的券给用户(seq_no 由调用方按 countOwned + 1 算)。
     * 撞 uk_coupon_customer_seq 说明并发时同一个 seq 被抢了,直接让异常冒出去,
     * 由全局异常处理器转成"请稍后重试",整个下单事务回滚 —— 券不会被用两次。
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
