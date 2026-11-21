package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.entity.CartEntity;

/** 购物车修改(数量 / 勾选)。条件更新用 Wrapper,不写 XML。 */
public interface CartUpdateMapper extends BaseMapper<CartEntity> {

}