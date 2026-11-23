package com.kangjian.cloud.cart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.cart.entity.CartEntity;
import org.springframework.stereotype.Repository;

@Repository
public interface CartAddMapper extends BaseMapper<CartEntity> {
    public int addCart(CartEntity cartEntity);

}