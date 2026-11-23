package com.kangjian.cloud.cart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.cart.entity.CartEntity;
import com.kangjian.cloud.cart.vo.CartVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface CartQueryMapper extends BaseMapper<CartEntity> {
    List<CartVO> selectCartWithPackage(@Param("customerId") Long customerId);
}