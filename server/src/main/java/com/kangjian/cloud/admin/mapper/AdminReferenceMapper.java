package com.kangjian.cloud.admin.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 管理端「删除前引用校验」与「删除后级联清理」的跨表入口。
 *
 * <p><b>为什么单独一个 Mapper,而不是塞进各域自己的 Mapper:</b>
 * 引用关系天然是跨域的 —— 套餐被订单 / 预约 / 号源 / 购物车引用,门店被订单 / 预约 /
 * 签到 / 排队引用。放进 {@code PackageMapper} 就得让商品域的 Mapper 知道订单表的结构,
 * 放进 {@code OrderMapper} 又反过来。集中在这里,「删一个东西之前要问哪些表」只有一处答案,
 * 以后加新的引用方也只改这一个文件。
 *
 * <p><b>删除的判定原则(全套 CRUD 域统一):</b>
 * <ul>
 *   <li><b>历史业务数据引用 → 拒绝删除</b>。订单、预约、签到、排队、已领取的券都是既成事实,
 *       删掉被引用方会让它们指向空,历史订单查不到套餐名、报告打不开。</li>
 *   <li><b>配置 / 临时数据引用 → 删除时级联清掉</b>。号源、购物车、门店套餐关联、
 *       套餐与组的关联都是"跟着主对象走的配置",主对象没了它们没有独立意义,
 *       让人先手工删几百条号源才能删一个套餐,只是把工作量转嫁给运营。</li>
 * </ul>
 * 这与「检查组」的做法一致:组内项随组级联删,但跨套餐引用要拦。
 *
 * <p>包名以 {@code .mapper} 结尾,项目的 {@code @MapperScan("com.kangjian.cloud.**.mapper")} 才会扫到。
 */
public interface AdminReferenceMapper {

    /* ==================== 套餐(package) ==================== */

    /** 该套餐被多少条订单明细引用(历史成交,不可悬空) */
    @Select("SELECT COUNT(*) FROM oms_order_item WHERE package_id = #{packageId}")
    long countOrderItemsByPackage(@Param("packageId") Long packageId);

    /** 该套餐被多少张预约引用(含已取消的:预约单是历史事实,删了套餐它就打不开) */
    @Select("SELECT COUNT(*) FROM app_appointment WHERE package_id = #{packageId}")
    long countAppointmentsByPackage(@Param("packageId") Long packageId);

    /** 该套餐下有多少号源(配置数据,删套餐时级联清) */
    @Select("SELECT COUNT(*) FROM pms_schedule WHERE package_id = #{packageId}")
    long countSchedulesByPackage(@Param("packageId") Long packageId);

    /** 该套餐下的号源 id(删套餐前先取 id,删完就查不到了;用于逐个失效 Redis 余量) */
    @Select("SELECT id FROM pms_schedule WHERE package_id = #{packageId}")
    List<Long> selectScheduleIdsByPackage(@Param("packageId") Long packageId);

    /** 删掉该套餐的全部号源(配置数据,物理删:号源无 deleted 列) */
    @Delete("DELETE FROM pms_schedule WHERE package_id = #{packageId}")
    int deleteSchedulesByPackage(@Param("packageId") Long packageId);

    /** 删掉购物车里指向该套餐的行(临时数据,物理删) */
    @Delete("DELETE FROM oms_cart WHERE package_id = #{packageId}")
    int deleteCartsByPackage(@Param("packageId") Long packageId);

    /** 删掉门店-套餐关联(配置数据,物理删) */
    @Delete("DELETE FROM pms_store_package WHERE package_id = #{packageId}")
    int deleteStorePackagesByPackage(@Param("packageId") Long packageId);

    /** 删掉该套餐与检查组的关联(组是字典,只删关联不删组) */
    @Delete("DELETE FROM pms_package_group WHERE package_id = #{packageId}")
    int deletePackageGroupLinks(@Param("packageId") Long packageId);

    /** 删掉该套餐的项级例外(套餐没了,例外没有意义) */
    @Delete("DELETE FROM pms_package_item_state WHERE package_id = #{packageId}")
    int deleteItemStatesByPackage(@Param("packageId") Long packageId);

    /* ==================== 门店(store) ==================== */

    /** 该门店被多少笔订单引用 */
    @Select("SELECT COUNT(*) FROM oms_order WHERE store_id = #{storeId}")
    long countOrdersByStore(@Param("storeId") Long storeId);

    /** 该门店被多少张预约引用 */
    @Select("SELECT COUNT(*) FROM app_appointment WHERE store_id = #{storeId}")
    long countAppointmentsByStore(@Param("storeId") Long storeId);

    /** 该门店有多少条签到记录(到店核验是既成事实) */
    @Select("SELECT COUNT(*) FROM app_checkin WHERE store_id = #{storeId}")
    long countCheckinsByStore(@Param("storeId") Long storeId);

    /** 该门店有多少条排队记录 */
    @Select("SELECT COUNT(*) FROM app_queue WHERE store_id = #{storeId}")
    long countQueuesByStore(@Param("storeId") Long storeId);

    /** 该门店下的号源 id(用于删除后逐个失效 Redis 余量) */
    @Select("SELECT id FROM pms_schedule WHERE store_id = #{storeId}")
    List<Long> selectScheduleIdsByStore(@Param("storeId") Long storeId);

    /** 删掉该门店的全部号源(配置数据) */
    @Delete("DELETE FROM pms_schedule WHERE store_id = #{storeId}")
    int deleteSchedulesByStore(@Param("storeId") Long storeId);

    /** 删掉购物车里指向该门店的行(临时数据) */
    @Delete("DELETE FROM oms_cart WHERE store_id = #{storeId}")
    int deleteCartsByStore(@Param("storeId") Long storeId);

    /** 删掉该门店的套餐关联(配置数据) */
    @Delete("DELETE FROM pms_store_package WHERE store_id = #{storeId}")
    int deleteStorePackagesByStore(@Param("storeId") Long storeId);

    /* ==================== 分类(category) ==================== */

    /** 该分类下有多少个未删除的套餐(有套餐就不能删分类:套餐详情里的分类名会变空) */
    @Select("SELECT COUNT(*) FROM pms_package WHERE category_id = #{categoryId} AND deleted = 0")
    long countPackagesByCategory(@Param("categoryId") Long categoryId);

    /* ==================== 优惠券(coupon) ==================== */

    /** 该券模板已被领取多少张(用户手里的券实例不能指向空模板) */
    @Select("SELECT COUNT(*) FROM mkt_coupon_user WHERE coupon_id = #{couponId}")
    long countCouponUsersByCoupon(@Param("couponId") Long couponId);

    /** 该券模板被多少笔订单使用(订单上的 coupon_id 是历史事实) */
    @Select("SELECT COUNT(*) FROM oms_order WHERE coupon_id = #{couponId}")
    long countOrdersByCoupon(@Param("couponId") Long couponId);

    /* ==================== 号源(schedule) ==================== */

    /**
     * 该号源下还有多少张有效预约(0 待体检 / 1 已完成 / 3 已改约)。
     *
     * <p>为什么调容量时要用它而不是只信 {@code pms_schedule.booked}:booked 是靠
     * 「扣号 +1 / 还号 -1」维护的计数,一旦历史上出现过「扣了号但事务回滚没补回来」
     * 或种子数据不准,它就会和实际预约数对不上(线上库里已经能查到这样的行)。
     * 容量调小时真正不能破坏的是「已经约出去的人」,所以取两者里大的那个当底线。
     */
    @Select("SELECT COUNT(*) FROM app_appointment "
            + "WHERE schedule_id = #{scheduleId} AND deleted = 0 AND status IN (0, 1, 3)")
    long countActiveAppointmentsBySchedule(@Param("scheduleId") Long scheduleId);

    /** 批量取号源 id(删除前收集,用于删除后失效 Redis 余量) */
    @Select("""
            <script>
            SELECT id FROM pms_schedule WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<Long> selectScheduleIdsIn(@Param("ids") Collection<Long> ids);
}
