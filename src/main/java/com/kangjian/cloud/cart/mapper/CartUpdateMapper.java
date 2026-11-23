package com.kangjian.cloud.cart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.cart.entity.CartEntity;

/** 购物车修改(数量 / 勾选)。条件更新用 Wrapper,不写 XML。 */
public interface CartUpdateMapper extends BaseMapper<CartEntity> {

}