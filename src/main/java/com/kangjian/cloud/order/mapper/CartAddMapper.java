package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.entity.CartEntity;
import org.springframework.stereotype.Repository;

@Repository
public interface CartAddMapper extends BaseMapper<CartEntity> {
    public int addCart(CartEntity cartEntity);

}