package com.kangjian.cloud.product.schedule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.vo.ScheduleDateVo;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

public interface ScheduleMapper extends BaseMapper<ScheduleEntity> {

    /** 按套餐/门店/日期范围,汇总每天剩余号数(一条 GROUP BY,不查明细) */
    List<ScheduleDateVo> selectDailyRemaining(@Param("packageId") Long packageId,
                                              @Param("storeId") Long storeId,
                                              @Param("from") LocalDate from,
                                              @Param("to") LocalDate to);

    /** 还号(取消预约/改约时用):booked - count,不允许扣成负数 */
    int release(@Param("id") Long id, @Param("count") int count);

    /** 下单扣号源:条件更新,余量不够时更新 0 行,由上层抛异常并回滚订单 */
    int book(@Param("id") Long id, @Param("count") int count);
}