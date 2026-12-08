package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import org.apache.ibatis.annotations.Update;


public interface OrderMapper extends BaseMapper<OrderEntity> {
    @Update("""
            UPDATE oms_order
               SET status = 1, pay_status = 1, pay_channel = #{payChannel},
                   trade_no = #{tradeNo}, pay_time = #{payTime}
             WHERE id = #{id} AND status = 0 AND pay_status = 0 AND deleted = 0
            """)
    int markPaidIfPending(OrderEntity order);
}
