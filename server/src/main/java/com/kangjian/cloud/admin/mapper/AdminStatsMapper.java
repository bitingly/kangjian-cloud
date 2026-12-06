package com.kangjian.cloud.admin.mapper;

import com.kangjian.cloud.admin.vo.StatItemVO;
import com.kangjian.cloud.admin.vo.StatStoreVO;
import com.kangjian.cloud.admin.vo.StatSummaryVO;
import com.kangjian.cloud.admin.vo.StatTrendVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端统计聚合(见 resources/mapper/AdminStatsMapper.xml)。
 *
 * 全部在库里聚合,不往堆内存捞明细 —— 订单表过十万行后,
 * 原来的 selectList(null) + Java stream 是"一次看板 = 一次全表扫 + 一次 O(N) 内存"。
 * 逻辑删除(deleted)由 MP 自动拼接;这里是手写 SQL,所以每条都要显式写 deleted = 0。
 * 包名以 .mapper 结尾,@MapperScan("com.kangjian.cloud.**.mapper") 会自动注册。
 */
public interface AdminStatsMapper {

    /**
     * 时间区间内:全部订单笔数 + 计入营业额部分的金额。
     * 对应工作台的"今日订单"与"今日营业额"(口径:笔数含未支付/已取消,金额只算已支付态)。
     */
    StatSummaryVO countAndPaidAmount(@Param("from") LocalDateTime from,
                                     @Param("to") LocalDateTime to,
                                     @Param("statuses") List<Integer> statuses);

    /** 已支付态订单的总笔数与总金额(不限时间) */
    StatSummaryVO sumPaidSummary(@Param("statuses") List<Integer> statuses);

    /** 按天统计订单笔数(label = MM-dd),一次查询覆盖整段区间 */
    List<StatTrendVO> countOrderByDay(@Param("from") LocalDateTime from,
                                      @Param("to") LocalDateTime to);

    /** 按月的已支付金额与笔数(label = yyyy-MM) */
    List<StatTrendVO> sumAmountByMonth(@Param("statuses") List<Integer> statuses,
                                       @Param("from") LocalDateTime from);

    /** 套餐销量排行:订单明细按套餐名快照聚合,只算已支付订单 */
    List<StatItemVO> selectPackageRank(@Param("statuses") List<Integer> statuses,
                                       @Param("limit") int limit);

    /** 门店销售排行:已支付订单按门店聚合 */
    List<StatStoreVO> selectStoreRank(@Param("statuses") List<Integer> statuses);
}
